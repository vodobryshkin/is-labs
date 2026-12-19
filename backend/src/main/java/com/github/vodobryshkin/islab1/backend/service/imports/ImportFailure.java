package com.github.vodobryshkin.islab1.backend.service.imports;

import com.github.vodobryshkin.islab1.backend.dto.common.ValidationIssue;
import jakarta.json.Json;
import jakarta.json.JsonObject;
import java.io.StringReader;
import java.util.List;
import lombok.Getter;

/**
 * Ошибка импорта с номером записи от единицы; техническая причина не попадает в HTTP-ответ.
 */
@Getter
public class ImportFailure extends RuntimeException {
    private static final long serialVersionUID = 1L;

    private static final String MESSAGE = "message";

    /**
     * Причина отказа, определяющая HTTP-ответ и необходимость компенсации.
     */
    public enum Kind {
        FORMAT, VALIDATION, CONFLICT, STORAGE, TOO_LARGE, UNSUPPORTED_FORMAT
    }

    private final Kind kind;
    private final Integer record;
    private final List<ValidationIssue> errors;

    /**
     * Создаёт отказ без списка нарушений.
     *
     * @param kind причина отказа
     * @param message описание для клиента
     * @param record номер записи или null
     */
    public ImportFailure(Kind kind, String message, Integer record) {
        this(kind, message, record, List.of(), null);
    }

    /**
     * Создаёт ошибку с деталями проверки полей.
     *
     * @param kind причина отказа
     * @param message описание для клиента
     * @param record номер записи или null
     * @param errors нарушения полей
     * @param cause внутренняя причина или null
     */
    public ImportFailure(Kind kind, String message, Integer record,
            List<ValidationIssue> errors, Throwable cause) {
        super(message, cause);
        this.kind = kind;
        this.record = record;
        this.errors = List.copyOf(errors);
    }

    /**
     * Возвращает сохраняемую в истории часть ошибки без внутренних исключений.
     *
     * @return описание для восстановления HTTP-ответа
     */
    public String detail() {
        var issues = Json.createArrayBuilder();
        for (ValidationIssue issue : errors) {
            issues.add(Json.createObjectBuilder().add("field", issue.getField())
                    .add("code", issue.getCode()).add(MESSAGE, issue.getMessage()));
        }
        var result = Json.createObjectBuilder().add("kind", kind.name())
                .add(MESSAGE, getMessage()).add("errors", issues);
        if (record != null) {
            result.add("record", record);
        }
        return result.build().toString();
    }

    /**
     * Восстанавливает ошибку импорта из результата фоновой обработки.
     *
     * @param detail описание из базы данных
     * @return ошибка с номером записи и нарушениями полей
     */
    public static ImportFailure fromDetail(String detail) {
        try (var reader = Json.createReader(new StringReader(detail))) {
            var json = reader.readObject();
            var issues = json.getJsonArray("errors").getValuesAs(JsonObject.class).stream()
                    .map(issue -> new ValidationIssue(issue.getString("field"),
                            issue.getString("code"), issue.getString(MESSAGE))).toList();
            return new ImportFailure(Kind.valueOf(json.getString("kind")),
                    json.getString(MESSAGE), json.containsKey("record")
                    ? json.getInt("record") : null, issues, null);
        }
    }
}
