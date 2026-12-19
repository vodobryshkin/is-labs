package com.github.vodobryshkin.islab1.backend.repository;

import com.github.vodobryshkin.islab1.backend.domain.ImportOperation;
import com.github.vodobryshkin.islab1.backend.domain.ImportStep;
import com.github.vodobryshkin.islab1.backend.dto.common.ListQuery;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.TypedQuery;
import jakarta.transaction.Transactional;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Хранилище истории. Фильтр владельца выбирает сервис по текущему пользователю.
 */
@ApplicationScoped
public class ImportOperationRepository {
    @PersistenceContext(unitName = "is-lab1")
    private EntityManager entityManager;

    /**
     * Сохраняет байты в той же транзакции, что и новую операцию.
     *
     * @param id номер операции
     * @param bytes исходный файл
     */
    public void saveSource(long id, byte[] bytes) {
        entityManager.createNativeQuery(
                "INSERT INTO import_sources (operation_id, content) VALUES (?, ?)")
                .setParameter(1, id).setParameter(2, bytes).executeUpdate();
    }

    /**
     * Возвращает исходный файл обрабатываемой операции.
     *
     * @param id номер операции
     * @return исходные байты
     */
    public byte[] source(long id) {
        return (byte[]) entityManager.createNativeQuery(
                "SELECT content FROM import_sources WHERE operation_id = ?")
                .setParameter(1, id).getSingleResult();
    }

    /**
     * Удаляет временные байты при фиксации конечного результата.
     *
     * @param id номер операции
     */
    public void discardSource(long id) {
        entityManager.createNativeQuery("DELETE FROM import_sources WHERE operation_id = ?")
                .setParameter(1, id).executeUpdate();
    }

    /**
     * Возвращает следующую порцию неотправленных команд.
     *
     * @return номера операций в порядке приёма
     */
    public List<Long> pendingCommands() {
        List<?> rows = entityManager.createNativeQuery("SELECT operation_id FROM import_sources "
                + "WHERE dispatch_pending ORDER BY operation_id LIMIT 100").getResultList();
        return rows.stream().map(value -> ((Number) value).longValue()).toList();
    }

    /**
     * Отмечает команду после подтверждения отправки брокером.
     *
     * @param id номер операции
     */
    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public void sent(long id) {
        entityManager.createNativeQuery("UPDATE import_sources SET dispatch_pending = false "
                + "WHERE operation_id = ? AND dispatch_pending")
                .setParameter(1, id).executeUpdate();
    }

    /**
     * Возвращает следующий шаг из БД без загрузки исходного файла.
     *
     * @param id номер операции
     * @return шаг или пустой результат для завершённой или удалённой операции
     */
    public Optional<ImportStep> nextStep(long id) {
        return entityManager.createQuery("SELECT i.step FROM ImportOperation i "
                + "WHERE i.id = :id AND i.step IS NOT NULL", ImportStep.class)
                .setParameter("id", id).getResultList().stream().findFirst();
    }

    /**
     * Читает конечный результат из БД без блокировки рабочего шага.
     *
     * @param id номер операции
     * @return число записей и описание ошибки либо пустой результат при ожидании
     */
    public Optional<Object[]> result(long id) {
        return entityManager.createQuery("SELECT i.addedCount, i.failureDetail "
                + "FROM ImportOperation i WHERE i.id = :id AND i.step IS NULL", Object[].class)
                .setParameter("id", id).getResultList().stream().findFirst();
    }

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
                ImportOperation.class, id, LockModeType.PESSIMISTIC_WRITE,
                Map.of("eclipselink.refresh", true)));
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
