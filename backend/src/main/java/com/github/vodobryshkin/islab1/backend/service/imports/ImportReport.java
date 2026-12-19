package com.github.vodobryshkin.islab1.backend.service.imports;

/**
 * Идентификатор принятой заявки и известный на момент ответа результат.
 */
public record ImportReport(long operationId, Integer addedCount, ImportFailure failure) {
    /**
     * Проверяет, ожидается ли завершение фоновой обработки.
     *
     * @return true, если итоговое число записей и ошибка ещё не получены
     */
    public boolean pending() {
        return addedCount == null && failure == null;
    }
}
