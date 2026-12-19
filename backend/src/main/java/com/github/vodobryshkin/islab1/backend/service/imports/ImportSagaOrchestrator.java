package com.github.vodobryshkin.islab1.backend.service.imports;

import com.github.vodobryshkin.islab1.backend.repository.ImportOperationRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.PersistenceException;
import jakarta.transaction.RollbackException;
import jakarta.transaction.Transactional;
import java.sql.SQLException;

/**
 * Продолжает импорт с зафиксированного шага. Окончательный технический отказ
 * назначает удаление объекта, а временный отказ оставляет команду для повтора.
 */
@ApplicationScoped
public class ImportSagaOrchestrator {
    @Inject
    private ImportSagaSteps steps;

    @Inject
    private ImportOperationRepository operations;

    @SuppressWarnings("checkstyle:MissingSwitchDefault")
    @Transactional(Transactional.TxType.NOT_SUPPORTED)
    void process(long id) {
        var next = operations.nextStep(id);
        while (next.isPresent()) {
            switch (next.orElseThrow()) {
                case STORE_FILE -> steps.store(id);
                case IMPORT_WORKERS -> insert(id);
                case DELETE_FILE -> steps.compensate(id);
            }
            next = operations.nextStep(id);
        }
    }

    private void insert(long id) {
        try {
            steps.insert(id);
        } catch (RuntimeException exception) {
            steps.reject(id, classify(exception));
        }
    }

    private ImportFailure classify(RuntimeException exception) {
        ImportFailure failure = null;
        boolean databaseError = false;
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof ImportFailure known) {
                failure = known;
            }
            if (cause instanceof SQLException sql) {
                if (transientFailure(sql.getSQLState())) {
                    throw exception;
                }
                if (failure == null) {
                    failure = storageFailure();
                }
            }
            databaseError |= cause instanceof PersistenceException
                    || cause instanceof RollbackException;
        }
        if (failure != null) {
            return failure;
        }
        if (databaseError) {
            throw exception;
        }
        return storageFailure();
    }

    private ImportFailure storageFailure() {
        return new ImportFailure(ImportFailure.Kind.STORAGE,
                "Failed to save the import. No objects were added.", null);
    }

    private boolean transientFailure(String state) {
        return state == null || state.startsWith("08") || state.startsWith("40")
                || state.startsWith("53") || state.startsWith("57");
    }
}
