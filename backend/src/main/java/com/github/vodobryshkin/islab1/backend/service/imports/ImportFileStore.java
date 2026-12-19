package com.github.vodobryshkin.islab1.backend.service.imports;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import java.net.URI;
import java.time.Duration;
import java.util.Objects;
import software.amazon.awssdk.auth.credentials.EnvironmentVariableCredentialsProvider;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

/**
 * Хранит исходные файлы импорта в закрытом бакете SeaweedFS.
 */
@ApplicationScoped
public class ImportFileStore {
    private S3Client client;
    private String bucket;

    @PostConstruct
    void open() {
        bucket = Objects.requireNonNull(System.getenv("S3_BUCKET"), "S3_BUCKET");
        client = S3Client.builder()
                .endpointOverride(URI.create(Objects.requireNonNull(
                        System.getenv("S3_ENDPOINT"), "S3_ENDPOINT")))
                .region(Region.US_EAST_1)
                .credentialsProvider(EnvironmentVariableCredentialsProvider.create())
                .forcePathStyle(true)
                .httpClientBuilder(UrlConnectionHttpClient.builder()
                        .connectionTimeout(Duration.ofSeconds(5))
                        .socketTimeout(Duration.ofSeconds(30)))
                .overrideConfiguration(config -> config.apiCallTimeout(Duration.ofSeconds(60)))
                .build();
    }

    /**
     * Сохраняет исходные байты целиком под ключом операции.
     *
     * @param key ключ файла
     * @param bytes содержимое файла
     */
    public void put(String key, byte[] bytes) {
        client.putObject(request -> request.bucket(bucket).key(key)
                .contentType("application/octet-stream"), RequestBody.fromBytes(bytes));
    }

    /**
     * Возвращает байты ранее загруженного файла по проверенному ключу.
     *
     * @param key ключ из истории импорта
     * @return исходный файл
     */
    public byte[] get(String key) {
        return client.getObjectAsBytes(request -> request.bucket(bucket).key(key)).asByteArray();
    }

    /**
     * Удаляет исходный файл при компенсации. Отсутствующий объект уже удалён.
     *
     * @param key ключ операции
     */
    public void delete(String key) {
        client.deleteObject(request -> request.bucket(bucket).key(key));
    }

    @PreDestroy
    void close() {
        client.close();
    }
}
