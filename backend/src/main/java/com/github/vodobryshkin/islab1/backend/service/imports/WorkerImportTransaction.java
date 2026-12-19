package com.github.vodobryshkin.islab1.backend.service.imports;

import com.github.vodobryshkin.islab1.backend.dto.worker.WorkerRequest;
import com.github.vodobryshkin.islab1.backend.service.Outcome;
import com.github.vodobryshkin.islab1.backend.service.WorkerOperationException;
import com.github.vodobryshkin.islab1.backend.service.WorkerService;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import java.util.List;

/**
 * Весь файл и успешный статус истории фиксируются одной транзакцией.
 */
@ApplicationScoped
public class WorkerImportTransaction {
    private final WorkerService workers;

    /**
     * Создаёт сервис транзакционной записи.
     *
     * @param workers операции создания работников
     */
    @Inject
    public WorkerImportTransaction(WorkerService workers) {
        this.workers = workers;
    }

    /**
     * Создаёт прокси для CDI.
     */
    protected WorkerImportTransaction() {
        this(null);
    }

    /**
     * Добавляет все записи в транзакции шага саги. Любой отказ откатывает весь файл.
     *
     * @param records проверенные записи
     * @param username владелец операции
     */
    @Transactional(Transactional.TxType.MANDATORY)
    public void importWorkers(List<WorkerRequest> records, String username) {
        for (int i = 0; i < records.size(); i++) {
            try {
                workers.create(records.get(i).toEntity(), username);
            } catch (WorkerOperationException exception) {
                ImportFailure.Kind kind = exception.getOutcome() == Outcome.CONFLICT
                        ? ImportFailure.Kind.CONFLICT : ImportFailure.Kind.VALIDATION;
                throw new ImportFailure(kind, exception.getMessage(), i + 1, List.of(), exception);
            } catch (RuntimeException exception) {
                throw new ImportFailure(ImportFailure.Kind.STORAGE,
                        "Failed to save the import. No objects were added.",
                        i + 1, List.of(), exception);
            }
        }
    }
}
