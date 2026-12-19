package com.github.vodobryshkin.islab1.backend.service.imports;

import com.github.vodobryshkin.islab1.backend.dto.worker.WorkerRequest;
import java.io.InputStream;
import java.util.List;
import java.util.Locale;

/**
 * Новый формат добавляется отдельной CDI-реализацией, без изменения сохранения и истории.
 */
public interface WorkerImportParser {
    /**
     * Возвращает имя формата.
     *
     * @return формат файла
     */
    String format();

    /**
     * Разбирает содержимое принятого файла.
     *
     * @param input исходный файл
     * @return записи в порядке загрузки
     */
    List<WorkerRequest> parse(InputStream input);

    /**
     * Выбирает обработчик выбранного формата.
     *
     * @param parsers зарегистрированные обработчики
     * @param format формат запроса или null для JSON
     * @return обработчик исходного файла
     * @throws ImportFailure если формат не поддерживается
     */
    static WorkerImportParser select(Iterable<WorkerImportParser> parsers, String format) {
        String name = format == null ? "json" : format.strip().toLowerCase(Locale.ROOT);
        for (WorkerImportParser parser : parsers) {
            if (parser.format().equals(name)) {
                return parser;
            }
        }
        throw new ImportFailure(ImportFailure.Kind.UNSUPPORTED_FORMAT,
                "Unsupported import format: " + name, null);
    }
}
