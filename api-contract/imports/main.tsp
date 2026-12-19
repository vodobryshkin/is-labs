import "../common/model/ListParameters.tsp";
import "../common/error/ValidationIssue.tsp";

using TypeSpec.Http;
using WorkersApi.Domain;
using WorkersApi.Errors;

@route("/imports")
@tag("Imports")
namespace WorkersApi.Imports;

model ImportOperation {
    id: int64;
    username: string;
    status: "IN_PROGRESS" | "SUCCESS" | "FAILED";
    added_count: int32 | null;
    @doc("В истории сохранена ссылка на исходный файл.")
    has_file: boolean;
}

@get
@summary("История текущего пользователя или всех пользователей для администратора.")
op listImports(...ListParameters, @query sort_by?: "id" = "id"):
    WorkersApi.Ok.OkResponse<WorkersApi.Ok.PageResponse<ImportOperation>> | BadRequestError | UnauthorizedError;

model ImportResult {
    operation_id: int64;
    status: "SUCCESS" | "FAILED";
    added_count: int32 | null;
    record: int32 | null;
    message?: string;
    errors: ValidationIssue[];
}

@doc("Файл принят. Конечный статус доступен в истории по operation_id.")
model PendingImport {
    operation_id: int64;
    status: "IN_PROGRESS";
    added_count: null;
    record: null;
    errors: ValidationIssue[];
}

model UploadResponse<Status extends int32, Body = ImportResult> {
    @statusCode statusCode: Status;
    @header contentType: "application/json";
    @body body: Body;
}

@post
@summary("Импортировать работников из исходного файла размером до 10 МиБ.")
op upload(
    ...WorkersApi.Security.CsrfTokenHeader,
    @query format?: "json" | "csv" = "json",
    @header contentType: "application/octet-stream",
    @body file: bytes,
): UploadResponse<201> | UploadResponse<202, PendingImport> | UploadResponse<400> | UploadResponse<409> | UploadResponse<413>
    | UploadResponse<415> | UploadResponse<422> | UploadResponse<500>
    | UnauthorizedError | ForbiddenError;

@get
@route("/{id}/file")
@summary("Скачать исходный файл своей операции. Администратору доступны все операции.")
op download(@path id: int64): {
    @statusCode statusCode: 200;
    @header contentType: "application/octet-stream";
    @header("Content-Disposition") disposition: string;
    @body file: bytes;
} | UnauthorizedError | NotFoundError | ErrorResult<503>;
