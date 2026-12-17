package com.github.vodobryshkin.islab1.backend.cache;

import java.util.Objects;
import org.eclipse.persistence.descriptors.ClassDescriptor;
import org.eclipse.persistence.internal.identitymaps.CacheKey;
import org.eclipse.persistence.internal.identitymaps.WeakCacheKey;
import org.eclipse.persistence.internal.identitymaps.WeakIdentityMap;
import org.eclipse.persistence.internal.sessions.AbstractSession;
import org.ehcache.Cache;
import org.ehcache.CacheManager;

/**
 * Хранит общие экземпляры сущности в Ehcache. Слабые ссылки EclipseLink сохраняют
 * идентичность объектов в графе связей и штатную блокировку по первичному ключу.
 * Вытеснение из Ehcache требует чтения из БД даже при живой слабой ссылке.
 */
public class EhcacheIdentityMap extends WeakIdentityMap {
    private static final long serialVersionUID = 1L;

    private final transient Cache<Object, Object> cache;

    /**
     * Создаёт карту общей сессии для одного типа сущностей.
     *
     * @param size начальный размер таблицы ключей EclipseLink
     * @param descriptor описание сущности
     * @param session сессия EclipseLink с менеджером Ehcache
     * @param isolated признак изолированной карты EclipseLink
     */
    public EhcacheIdentityMap(int size, ClassDescriptor descriptor, AbstractSession session,
            boolean isolated) {
        super(size, descriptor, session, isolated);
        @SuppressWarnings("PMD.CloseResource")
        CacheManager manager = (CacheManager) session.getProperty(
                EhcacheSessionListener.MANAGER_PROPERTY);
        String alias = descriptor.getAlias();
        cache = Objects.requireNonNull(manager.getCache(alias, Object.class, Object.class),
                () -> "Нет кэша для сущности " + alias);
    }

    /**
     * Возвращает ключ объекта из Ehcache либо ключ, необходимый для слияния
     * или повторного входа потока при построении циклической связи.
     *
     * @param id первичный ключ
     * @param forMerge признак слияния изменений
     * @return ключ EclipseLink или null при промахе
     */
    @Override
    @SuppressWarnings("PMD.CompareObjectsWithEquals")
    public CacheKey getCacheKey(Object id, boolean forMerge) {
        Object resident = cache.get(id);
        CacheKey key = super.getCacheKey(id, forMerge);
        if (key != null && (forMerge || key.getActiveThread() == Thread.currentThread()
                || resident != null && resident == key.getObject())) {
            return key;
        }
        return null;
    }

    /**
     * Создаёт ключ, который публикует загруженное состояние под блокировкой EclipseLink.
     *
     * @param id первичный ключ
     * @param object объект или null до загрузки
     * @param version версия для оптимистической блокировки
     * @param readTime время чтения из БД
     * @return ключ общей карты
     */
    @Override
    public CacheKey createCacheKey(Object id, Object object, Object version, long readTime) {
        return new EntityKey(id, object, version, readTime, isIsolated, cache);
    }

    /**
     * Сохраняет готовый объект и его версию под той же блокировкой, что и при чтении.
     *
     * @param id первичный ключ
     * @param object объект для сохранения
     * @param version версия для оптимистической блокировки
     * @param readTime время чтения из БД
     * @return ключ сохранённого объекта
     */
    @Override
    public CacheKey put(Object id, Object object, Object version, long readTime) {
        CacheKey key = acquireLock(id, false, false);
        try {
            key.setObject(object);
            key.setWriteLockValue(version);
            key.setReadTime(readTime);
            return key;
        } finally {
            key.release();
        }
    }

    private static final class EntityKey extends WeakCacheKey {
        private static final long serialVersionUID = 1L;

        private final transient Cache<Object, Object> cache;

        private EntityKey(Object id, Object object, Object version, long readTime,
                boolean isolated, Cache<Object, Object> cache) {
            super(id, object, version, readTime, isolated);
            this.cache = cache;
        }

        @Override
        public void setObject(Object object) {
            Object previous = getObject();
            super.setObject(object);
            if (getOwningMap() == null) {
                return;
            }
            if (object != null) {
                cache.put(getKey(), object);
            } else if (previous != null) {
                cache.remove(getKey(), previous);
            }
        }

        @Override
        public void setReadTime(long readTime) {
            super.setReadTime(readTime);
            Object object = getObject();
            if (getOwningMap() != null && object != null) {
                cache.put(getKey(), object);
            }
        }

        @Override
        public int getInvalidationState() {
            if (!cache.containsKey(getKey())) {
                return CACHE_KEY_INVALID;
            }
            return super.getInvalidationState();
        }

        @Override
        public void setInvalidationState(int state) {
            super.setInvalidationState(state);
            Object object = getObject();
            if (state == CACHE_KEY_INVALID && object != null) {
                cache.remove(getKey(), object);
            }
        }
    }
}
