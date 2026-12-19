package com.github.vodobryshkin.islab1.backend.service.imports;

import com.github.vodobryshkin.islab1.backend.domain.ImportOperation;
import com.github.vodobryshkin.islab1.backend.domain.ImportStep;
import com.github.vodobryshkin.islab1.backend.repository.ImportOperationRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Any;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import java.io.ByteArrayInputStream;
import java.util.Optional;

/**
 * Выполняет каждый шаг под блокировкой заявки в отдельной транзакции БД.
 * S3 не участвует в JTA: повтор PUT и DELETE использует один и тот же ключ.
 */
@ApplicationScoped
@Transactional(Transactional.TxType.REQUIRES_NEW)
public class ImportSagaSteps {
    @Inject
    private ImportOperationRepository operations;
    @Inject
    private ImportFileStore files;
    @Inject
    @Any
    private Instance<WorkerImportParser> parsers;
    @Inject
    private WorkerImportValidator validator;
    @Inject
    private WorkerImportTransaction transaction;

    void store(long id) {
        current(id, ImportStep.STORE_FILE).ifPresent(operation -> {
            files.put(operation.sourceKey(), operations.source(id));
            operation.stored();
        });
    }

    void insert(long id) {
        current(id, ImportStep.IMPORT_WORKERS).ifPresent(operation -> {
            if (Long.valueOf(id).equals(Long.getLong("islab1.import.failBeforeWorkers"))) {
                throw new IllegalStateException("Simulated failure before worker insertion.");
            }
            var parser = WorkerImportParser.select(parsers, operation.getSourceFormat());
            var records = parser.parse(new ByteArrayInputStream(operations.source(id)));
            validator.validate(records);
            transaction.importWorkers(records, operation.getUser().getUsername());
            operation.attachFile(operation.sourceKey());
            operation.succeed(records.size());
            operations.discardSource(id);
        });
    }

    void reject(long id, ImportFailure failure) {
        current(id, ImportStep.IMPORT_WORKERS).ifPresent(operation -> {
            boolean compensate = failure.getKind() == ImportFailure.Kind.STORAGE;
            operation.reject(failure.detail(), compensate);
            if (!compensate) {
                operations.discardSource(id);
            }
        });
    }

    void compensate(long id) {
        current(id, ImportStep.DELETE_FILE).ifPresent(operation -> {
            files.delete(operation.sourceKey());
            operations.discardSource(id);
            operation.fail();
        });
    }

    private Optional<ImportOperation> current(long id, ImportStep expected) {
        return operations.findForUpdate(id).filter(operation -> operation.getStep() == expected);
    }
}
