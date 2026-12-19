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
     * Начало сохраняется независимо от будущего отката импортируемых данных.
     */
    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public long start(String username) {
        User owner = users.findByUsername(username).orElseThrow();
        ImportOperation operation = new ImportOperation(owner);
        repository.save(operation);
        return operation.getId();
    }

    /**
     * Вызывается внутри транзакции импорта: статус и данные фиксируются вместе.
     */
    @Transactional(Transactional.TxType.MANDATORY)
    public void succeed(long id, int addedCount) {
        operation(id).succeed(addedCount);
    }

    /**
     * Вызывается после выхода из неуспешной транзакции импорта.
     */
    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public void fail(long id) {
        operation(id).fail();
    }

    /**
     * Сохраняет связь с загруженным файлом независимо от результата разбора.
     *
     * @param id номер операции
     * @param key ключ записанного объекта
     */
    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public void attachFile(long id, String key) {
        operation(id).attachFile(key);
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

    private ImportOperation operation(long id) {
        return repository.findForUpdate(id)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Import operation does not exist."));
    }
}
