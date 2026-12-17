package com.github.vodobryshkin.islab1.backend.service.imports;

import com.github.vodobryshkin.islab1.backend.dto.worker.WorkerRequest;
import com.github.vodobryshkin.islab1.backend.json.StrictDeserializer;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.json.Json;
import jakarta.json.JsonException;
import jakarta.json.bind.Jsonb;
import jakarta.json.bind.JsonbException;
import jakarta.json.stream.JsonParser;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Читает массив по одной записи; типы чисел и строк проверяются так же строго, как в CRUD.
 */
@ApplicationScoped
public class JsonWorkerImportParser implements WorkerImportParser {
    private final Jsonb jsonb = StrictDeserializer.createJsonb();

    @Override
    public String format() {
        return "json";
    }

    @Override
    public List<WorkerRequest> parse(InputStream input) {
        try (JsonParser parser = Json.createParser(input)) {
            if (!parser.hasNext() || parser.next() != JsonParser.Event.START_ARRAY) {
                throw new ImportFailure(ImportFailure.Kind.FORMAT,
                        "The import file must contain a JSON array.", null);
            }
            List<WorkerRequest> records = readArray(parser);
            if (parser.hasNext()) {
                throw new ImportFailure(ImportFailure.Kind.FORMAT,
                        "Unexpected content after the JSON array.", null);
            }
            return records;
        } catch (JsonException exception) {
            throw invalidJson(null, exception);
        }
    }

    private List<WorkerRequest> readArray(JsonParser parser) {
        List<WorkerRequest> records = new ArrayList<>();
        while (true) {
            int record = records.size() + 1;
            try {
                if (!parser.hasNext()) {
                    throw new ImportFailure(ImportFailure.Kind.FORMAT,
                            "The JSON array is not complete.", record);
                }
                JsonParser.Event event = parser.next();
                if (event == JsonParser.Event.END_ARRAY) {
                    return List.copyOf(records);
                }
                if (event != JsonParser.Event.START_OBJECT) {
                    throw new ImportFailure(ImportFailure.Kind.FORMAT,
                            "Each import record must be a JSON object.", record);
                }
                if (records.size() >= WorkerImportValidator.MAX_RECORDS) {
                    throw new ImportFailure(ImportFailure.Kind.TOO_LARGE,
                            "The file must not contain more than 10000 records.", record);
                }
                records.add(jsonb.fromJson(parser.getObject().toString(), WorkerRequest.class));
            } catch (JsonException | JsonbException exception) {
                throw invalidJson(record, exception);
            }
        }
    }

    private ImportFailure invalidJson(Integer record, Exception cause) {
        return new ImportFailure(ImportFailure.Kind.FORMAT,
                "The file contains invalid JSON or a value of the wrong type.",
                record, List.of(), cause);
    }

    /**
     * Освобождает ресурсы JSON-B при уничтожении компонента.
     *
     * @throws IllegalStateException если закрытие JSON-B завершилось ошибкой
     */
    @PreDestroy
    public void close() {
        try {
            jsonb.close();
        } catch (Exception exception) {
            throw new IllegalStateException("Could not close the JSON import parser.", exception);
        }
    }
}
