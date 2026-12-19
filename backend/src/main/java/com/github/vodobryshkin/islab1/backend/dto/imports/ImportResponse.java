package com.github.vodobryshkin.islab1.backend.dto.imports;

import com.github.vodobryshkin.islab1.backend.domain.ImportStatus;
import com.github.vodobryshkin.islab1.backend.dto.common.ValidationIssue;
import com.github.vodobryshkin.islab1.backend.service.imports.ImportFailure;
import com.github.vodobryshkin.islab1.backend.service.imports.ImportReport;
import jakarta.json.bind.annotation.JsonbNillable;
import jakarta.json.bind.annotation.JsonbProperty;
import java.util.List;
import java.util.Optional;
import lombok.Getter;

/**
 * Результат загрузки; operation_id позволяет найти попытку в истории.
 */
@Getter
public class ImportResponse {
    @JsonbProperty("operation_id")
    private final long operationId;
    private final ImportStatus status;
    @JsonbNillable
    @JsonbProperty("added_count")
    private final Integer addedCount;
    @JsonbNillable
    private final Integer record;
    private final String message;
    private final List<ValidationIssue> errors;

    /**
     * Формирует ответ о принятой или завершённой операции.
     *
     * @param report состояние импорта к моменту ответа
     */
    public ImportResponse(ImportReport report) {
        operationId = report.operationId();
        addedCount = report.addedCount();
        var failure = Optional.ofNullable(report.failure());
        status = report.pending() ? ImportStatus.IN_PROGRESS
                : failure.isPresent() ? ImportStatus.FAILED : ImportStatus.SUCCESS;
        record = failure.map(ImportFailure::getRecord).orElse(null);
        message = failure.map(ImportFailure::getMessage).orElse(null);
        errors = failure.map(ImportFailure::getErrors).orElseGet(List::of);
    }
}
