package com.github.vodobryshkin.islab1.backend.service;

import com.github.vodobryshkin.islab1.backend.domain.ImportOperation;
import com.github.vodobryshkin.islab1.backend.domain.User;
import com.github.vodobryshkin.islab1.backend.dto.common.ListQuery;
import com.github.vodobryshkin.islab1.backend.dto.common.PageResponse;
import com.github.vodobryshkin.islab1.backend.dto.imports.ImportOperationResponse;
import com.github.vodobryshkin.islab1.backend.repository.ImportOperationRepository;
import com.github.vodobryshkin.islab1.backend.repository.UserRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import java.util.Optional;

/**
 * Права просмотра и транзакционные границы истории импорта.
 */
@ApplicationScoped
public class ImportHistoryService {
    private final ImportOperationRepository repository;
    private final UserRepository users;

    /**
     * Создаёт сервис истории.
     *
     * @param repository операции импорта
     * @param users пользователи и их текущие права
     */
    @Inject
    public ImportHistoryService(ImportOperationRepository repository, UserRepository users) {
        this.repository = repository;
        this.users = users;
    }

    /**
     * Создаёт прокси сервиса для CDI.
     */
    protected ImportHistoryService() {
        this(null, null);
    }

    /**
     * Владелец определяется по аутентифицированному имени, а не параметру URL.
     */
    @Transactional
    public PageResponse<ImportOperationResponse> list(String username, ListQuery query) {
        Long ownerId = ownerFilter(username);

        return new PageResponse<>(repository.findPage(ownerId, query).stream()
                .map(ImportOperationResponse::new).toList(),
                query.getPage(), query.getPageSize(), repository.count(ownerId));
    }

    /**
     * Создаёт заявку, сохраняет исходный файл и задание на отправку одной транзакцией.
     *
     * @param username владелец заявки
     * @param format формат исходного файла
     * @param source исходные байты или null при отказе до приёма файла
     * @return идентификатор операции
     */
    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public long start(String username, String format, byte[] source) {
        User owner = users.findByUsername(username).orElseThrow();
        ImportOperation operation = new ImportOperation(owner);
        if (source == null) {
            operation.fail();
        } else {
            operation.enqueue(format);
        }
        repository.save(operation);
        if (source != null) {
            repository.saveSource(operation.getId(), source);
        }
        return operation.getId();
    }

    /**
     * Проверяет права владельца или администратора перед чтением из S3.
     *
     * @param id номер операции
     * @param username имя текущего пользователя
     * @return ключ файла или пустой результат при отсутствии доступа или файла
     */
    @Transactional
    public Optional<String> fileKey(long id, String username) {
        return repository.fileKey(id, ownerFilter(username));
    }

    private Long ownerFilter(String username) {
        User caller = users.findByUsername(username).orElseThrow();
        return caller.isAdmin() ? null : caller.getId();
    }
}
