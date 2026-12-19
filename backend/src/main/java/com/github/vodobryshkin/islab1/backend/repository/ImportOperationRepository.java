package com.github.vodobryshkin.islab1.backend.repository;

import com.github.vodobryshkin.islab1.backend.domain.ImportOperation;
import com.github.vodobryshkin.islab1.backend.dto.common.ListQuery;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.TypedQuery;
import jakarta.transaction.Transactional;
import java.util.List;
import java.util.Optional;

/**
 * Хранилище истории. Фильтр владельца выбирает сервис по текущему пользователю.
 */
@ApplicationScoped
public class ImportOperationRepository {
    @PersistenceContext(unitName = "is-lab1")
    private EntityManager entityManager;

    /**
     * Сохраняет запись истории и отправляет изменения в БД в текущей транзакции.
     *
     * @param operation новая операция импорта
     */
    @Transactional(Transactional.TxType.MANDATORY)
    public void save(ImportOperation operation) {
        entityManager.persist(operation);
        entityManager.flush();
    }

    /**
     * Ищет запись истории и блокирует её до завершения транзакции смены статуса.
     *
     * @param id ID операции импорта
     * @return запись истории или пустой результат
     */
    @Transactional(Transactional.TxType.MANDATORY)
    public Optional<ImportOperation> findForUpdate(long id) {
        return Optional.ofNullable(entityManager.find(
                ImportOperation.class, id, LockModeType.PESSIMISTIC_WRITE));
    }

    /**
     * Возвращает ключ файла операции, доступной текущему пользователю.
     *
     * @param id номер операции
     * @param ownerId идентификатор владельца или null для администратора
     * @return ключ либо пустой результат для недоступного или отсутствующего файла
     */
    public Optional<String> fileKey(long id, Long ownerId) {
        String filter = ownerId == null ? "" : " AND i.user.id = :ownerId";
        var query = entityManager.createQuery(
                "SELECT i.objectKey FROM ImportOperation i WHERE i.id = :id"
                        + " AND i.objectKey IS NOT NULL" + filter, String.class)
                .setParameter("id", id);
        if (ownerId != null) {
            query.setParameter("ownerId", ownerId);
        }
        return query.getResultList().stream().findFirst();
    }

    /**
     * Возвращает страницу доступных операций в порядке их идентификаторов.
     *
     * @param ownerId владелец или null для администратора
     * @param query параметры страницы
     * @return выбранные операции
     */
    public List<ImportOperation> findPage(Long ownerId, ListQuery query) {
        String order = query.isAscending() ? "ASC" : "DESC";
        TypedQuery<ImportOperation> request = entityManager.createQuery(
                "SELECT i FROM ImportOperation i" + ownerFilter(ownerId)
                        + " ORDER BY i.id " + order, ImportOperation.class);
        if (ownerId != null) {
            request.setParameter("ownerId", ownerId);
        }
        long offset = (long) (query.getPage() - 1) * query.getPageSize();

        return request.setFirstResult((int) Math.min(offset, Integer.MAX_VALUE))
                .setMaxResults(query.getPageSize())
                .getResultList();
    }

    /**
     * Возвращает число операций, доступных пользователю.
     *
     * @param ownerId владелец или null для администратора
     * @return число операций
     */
    public long count(Long ownerId) {
        TypedQuery<Long> request = entityManager.createQuery(
                "SELECT COUNT(i) FROM ImportOperation i" + ownerFilter(ownerId), Long.class);
        if (ownerId != null) {
            request.setParameter("ownerId", ownerId);
        }
        return request.getSingleResult();
    }

    private String ownerFilter(Long ownerId) {
        return ownerId == null ? "" : " WHERE i.user.id = :ownerId";
    }
}
