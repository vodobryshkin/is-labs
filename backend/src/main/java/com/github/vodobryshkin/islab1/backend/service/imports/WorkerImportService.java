package com.github.vodobryshkin.islab1.backend.service.imports;

import com.github.vodobryshkin.islab1.backend.repository.ImportOperationRepository;
import com.github.vodobryshkin.islab1.backend.service.ImportHistoryService;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Any;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import jakarta.persistence.PersistenceException;
import jakarta.transaction.Transactional;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Принимает исходный файл и возвращает результат или идентификатор фоновой операции.
 */
@ApplicationScoped
public class WorkerImportService {
    public static final int MAX_FILE_BYTES = 10 * 1024 * 1024;
    private final Instance<WorkerImportParser> parsers;
    private final ImportOperationRepository operations;
    private final ImportHistoryService history;

    /**
     * Создаёт сервис приёма импорта.
     *
     * @param parsers обработчики форматов
     * @param operations результаты обработки
     * @param history приём файлов и сохранение истории
     */
    @Inject
    public WorkerImportService(@Any Instance<WorkerImportParser> parsers,
            ImportOperationRepository operations, ImportHistoryService history) {
        this.parsers = parsers;
        this.operations = operations;
        this.history = history;
    }

    /**
     * Создаёт прокси сервиса для CDI.
     */
    protected WorkerImportService() {
        this(null, null, null);
    }

    /**
     * Сохраняет заявку и ожидает фоновый результат до истечения срока HTTP-запроса.
     *
     * @param input байты загруженного файла
     * @param format выбранный формат JSON или CSV
     * @param username имя владельца операции
     * @return результат либо номер принятой операции, которая ещё выполняется
     */
    @Transactional(Transactional.TxType.NOT_SUPPORTED)
    public ImportReport importFile(InputStream input, String format, String username) {
        String selected;
        byte[] bytes;
        try {
            selected = WorkerImportParser.select(parsers, format).format();
            bytes = read(input);
        } catch (ImportFailure failure) {
            return new ImportReport(history.start(username, null, null), null, failure);
        }
        long id = history.start(username, selected, bytes);
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while (System.nanoTime() - deadline < 0) {
            try {
                var result = operations.result(id);
                if (result.isPresent()) {
                    Object[] row = result.orElseThrow();
                    String detail = (String) row[1];
                    return new ImportReport(id, (Integer) row[0],
                            detail == null ? null : ImportFailure.fromDetail(detail));
                }
                TimeUnit.MILLISECONDS.sleep(150);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                break;
            } catch (PersistenceException exception) {
                break;
            }
        }
        return new ImportReport(id, null, null);
    }

    private byte[] read(InputStream input) {
        if (input == null) {
            throw new ImportFailure(ImportFailure.Kind.FORMAT, "The import file is empty.", null);
        }
        try {
            byte[] bytes = input.readNBytes(MAX_FILE_BYTES + 1);
            if (bytes.length > MAX_FILE_BYTES) {
                throw new ImportFailure(ImportFailure.Kind.TOO_LARGE,
                        "The import file must not exceed 10 MiB.", null);
            }
            return bytes;
        } catch (IOException exception) {
            throw new ImportFailure(ImportFailure.Kind.FORMAT,
                    "The import file could not be read.", null, List.of(), exception);
        }
    }
}
