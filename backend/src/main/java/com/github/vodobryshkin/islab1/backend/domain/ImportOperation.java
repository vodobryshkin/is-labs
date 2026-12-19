package com.github.vodobryshkin.islab1.backend.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import java.util.Objects;
import lombok.Getter;

/**
 * История одной попытки импорта. Завершённая операция больше не меняет состояние.
 */
@Entity
@Table(name = "import_operations")
@Getter
public class ImportOperation {
    @Id
    @SequenceGenerator(name = "import_operations_seq",
            sequenceName = "import_operations_id_seq", allocationSize = 1)
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "import_operations_seq")
    private Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    @NotNull
    private User user;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    @NotNull
    private ImportStatus status;

    @Column(name = "added_count")
    @PositiveOrZero
    private Integer addedCount;

    @Column(name = "object_key")
    private String objectKey;

    @Enumerated(EnumType.STRING)
    private ImportStep step;

    @Column(name = "source_format")
    private String sourceFormat;

    @Column(name = "failure_detail")
    private String failureDetail;

    /**
     * Ставит принятый файл в очередь на отправку команды.
     *
     * @param format формат исходного файла
     */
    public void enqueue(String format) {
        requireInProgress();
        sourceFormat = Objects.requireNonNull(format);
        step = ImportStep.STORE_FILE;
    }

    /**
     * Возвращает ключ операции, в том числе до публикации ссылки в истории.
     *
     * @return ключ исходного файла
     */
    public String sourceKey() {
        return "imports/" + id + "/source." + sourceFormat;
    }

    /**
     * Отмечает подтверждение записи исходного файла.
     */
    public void stored() {
        step = ImportStep.IMPORT_WORKERS;
    }

    /**
     * Сохраняет причину отказа и назначает компенсацию технической ошибки.
     *
     * @param detail описание ошибки для ответа клиенту
     * @param compensate требуется ли удалить файл
     */
    public void reject(String detail, boolean compensate) {
        failureDetail = detail;
        if (compensate) {
            step = ImportStep.DELETE_FILE;
        } else {
            attachFile(sourceKey());
            fail();
        }
    }

    /**
     * Связывает выполняющуюся операцию с сохранённым исходным файлом.
     *
     * @param key ключ объекта в хранилище
     */
    public void attachFile(String key) {
        requireInProgress();
        objectKey = Objects.requireNonNull(key);
    }

    /** Конструктор для JPA. */
    public ImportOperation() {
        // Провайдер заполняет поля после создания экземпляра.
    }

    /**
     * Создаёт незавершённую операцию для вошедшего пользователя.
     */
    public ImportOperation(User user) {
        this.user = Objects.requireNonNull(user);
        status = ImportStatus.IN_PROGRESS;
    }

    /**
     * Фиксирует число добавленных работников при успехе.
     */
    public void succeed(int count) {
        requireInProgress();
        if (count < 0) {
            throw new IllegalArgumentException("Added count must not be negative.");
        }
        addedCount = count;
        status = ImportStatus.SUCCESS;
        finish();
    }

    /**
     * Завершает операцию ошибкой без числа добавленных работников.
     */
    public void fail() {
        requireInProgress();
        status = ImportStatus.FAILED;
        finish();
    }

    @SuppressWarnings("PMD.NullAssignment")
    private void finish() {
        step = null;
        sourceFormat = null;
    }

    private void requireInProgress() {
        if (status != ImportStatus.IN_PROGRESS) {
            throw new IllegalStateException("Import operation has already finished.");
        }
    }
}
