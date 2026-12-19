package com.github.vodobryshkin.islab1.backend.resource;

import com.github.vodobryshkin.islab1.backend.dto.common.ErrorResponse;
import com.github.vodobryshkin.islab1.backend.dto.common.ListQuery;
import com.github.vodobryshkin.islab1.backend.dto.imports.ImportResponse;
import com.github.vodobryshkin.islab1.backend.service.ImportHistoryService;
import com.github.vodobryshkin.islab1.backend.service.imports.ImportFileStore;
import com.github.vodobryshkin.islab1.backend.service.imports.ImportReport;
import com.github.vodobryshkin.islab1.backend.service.imports.WorkerImportService;
import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.CacheControl;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;
import java.io.InputStream;
import java.util.Set;
import software.amazon.awssdk.core.exception.SdkException;

/**
 * История импорта. Доступ без входа закрыт общим ограничением web.xml.
 */
@Path("/imports")
@RequestScoped
@Produces(MediaType.APPLICATION_JSON)
public class ImportResource {
    private final ImportHistoryService history;
    private final RequestReader reader;
    private final WorkerImportService imports;
    private final ImportFileStore files;

    /**
     * Создаёт ресурс загрузки, просмотра истории и скачивания файлов.
     *
     * @param history история и проверка прав
     * @param reader параметры страницы
     * @param imports сервис импорта
     * @param files хранилище исходных файлов
     */
    @Inject
    public ImportResource(ImportHistoryService history, RequestReader reader,
            WorkerImportService imports, ImportFileStore files) {
        this.files = files;
        this.history = history;
        this.reader = reader;
        this.imports = imports;
    }

    /**
     * Создаёт прокси ресурса для CDI.
     */
    public ImportResource() {
        this(null, null, null, null);
    }

    /**
     * Возвращает страницу доступных пользователю операций.
     *
     * @param request запрос с аутентифицированным пользователем
     * @param uriInfo параметры страницы
     * @return 200 со страницей истории
     */
    @GET
    public Response list(@Context HttpServletRequest request, @Context UriInfo uriInfo) {
        ListQuery query = reader.listQuery(uriInfo.getQueryParameters(), Set.of("id"));
        return Response.ok(history.list(request.getUserPrincipal().getName(), query))
                .cacheControl(noStore()).build();
    }

    /**
     * Возвращает исходный файл владельцу операции или администратору.
     *
     * @param id идентификатор операции
     * @param request запрос с аутентифицированным пользователем
     * @return 200 с файлом, 404 для недоступного файла или 503 при ошибке S3
     */
    @GET
    @Path("/{id}/file")
    @Produces(MediaType.APPLICATION_OCTET_STREAM)
    public Response download(@PathParam("id") long id, @Context HttpServletRequest request) {
        var key = history.fileKey(id, request.getUserPrincipal().getName());
        if (key.isEmpty()) {
            return fileError(404, "Import file not found.");
        }
        String objectKey = key.orElseThrow();
        String extension = objectKey.endsWith(".csv") ? ".csv" : ".json";
        try {
            return Response.ok(files.get(objectKey), MediaType.APPLICATION_OCTET_STREAM)
                    .header("Content-Disposition", "attachment; filename=\"import-"
                            + id + extension + "\"")
                    .cacheControl(noStore()).build();
        } catch (SdkException exception) {
            return fileError(503, "Import file storage is unavailable.");
        }
    }

    private Response fileError(int status, String message) {
        return Response.status(status).type(MediaType.APPLICATION_JSON)
                .entity(new ErrorResponse(message)).cacheControl(noStore()).build();
    }

    private CacheControl noStore() {
        CacheControl cache = new CacheControl();
        cache.setNoStore(true);
        return cache;
    }

    /**
     * Создаёт операцию импорта и ожидает её результат в пределах срока запроса.
     *
     * @param input байты файла
     * @param format выбранный формат
     * @param request запрос с аутентифицированным пользователем
     * @return 201 при успехе, 202 при ожидании, 4xx при отказе или 500 при ошибке хранения
     */
    @POST
    public Response upload(InputStream input, @QueryParam("format")
            @DefaultValue("json") String format,
            @Context HttpServletRequest request) {
        String username = request.getUserPrincipal().getName();
        ImportReport report = imports.importFile(input, format, username);
        if (report.pending()) {
            return Response.accepted(new ImportResponse(report)).cacheControl(noStore()).build();
        }
        int status = report.failure() == null ? 201 : switch (report.failure().getKind()) {
            case FORMAT -> 400;
            case VALIDATION -> 422;
            case CONFLICT -> 409;
            case STORAGE -> 500;
            case TOO_LARGE -> 413;
            case UNSUPPORTED_FORMAT -> 415;
        };
        return Response.status(status).entity(new ImportResponse(report))
                .cacheControl(noStore()).build();
    }
}
