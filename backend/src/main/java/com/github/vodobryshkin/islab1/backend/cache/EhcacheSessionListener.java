package com.github.vodobryshkin.islab1.backend.cache;

import java.net.MalformedURLException;
import java.net.URL;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import org.eclipse.persistence.descriptors.ClassDescriptor;
import org.eclipse.persistence.sessions.Session;
import org.eclipse.persistence.sessions.SessionEvent;
import org.eclipse.persistence.sessions.SessionEventAdapter;
import org.ehcache.CacheManager;
import org.ehcache.core.EhcacheManager;
import org.ehcache.core.internal.statistics.DefaultStatisticsService;
import org.ehcache.core.spi.service.StatisticsService;
import org.ehcache.xml.XmlConfiguration;

/**
 * Управляет менеджером Ehcache в течение жизни общей сессии EclipseLink.
 * Путь к внешнему XML задаётся свойством JVM {@code islab1.ehcache.config}.
 */
public class EhcacheSessionListener extends SessionEventAdapter {
    static final String MANAGER_PROPERTY = CacheManager.class.getName();
    static final String STATISTICS_PROPERTY = StatisticsService.class.getName();

    /**
     * Создаёт менеджер из XML и подключает к общей сессии кэш каждого типа сущностей.
     *
     * @param event событие открытия сессии
     */
    @Override
    public void postLogin(SessionEvent event) {
        String path = System.getProperty("islab1.ehcache.config");
        URL configUrl;
        if (path == null) {
            configUrl = Objects.requireNonNull(
                    EhcacheSessionListener.class.getResource("/ehcache.xml"),
                    "Отсутствует ресурс /ehcache.xml");
        } else {
            try {
                configUrl = Path.of(path).toUri().toURL();
            } catch (MalformedURLException exception) {
                throw new IllegalArgumentException("Некорректный путь к Ehcache XML: " + path,
                        exception);
            }
        }

        XmlConfiguration config = new XmlConfiguration(configUrl,
                Thread.currentThread().getContextClassLoader());
        Session session = event.getSession();
        StatisticsService statistics = new DefaultStatisticsService();
        @SuppressWarnings("PMD.CloseResource")
        CacheManager manager = new EhcacheManager(config, List.of(statistics));
        manager.init();
        session.setProperty(MANAGER_PROPERTY, manager);
        try {
            for (ClassDescriptor descriptor : session.getDescriptors().values()) {
                descriptor.setIdentityMapClass(EhcacheIdentityMap.class);
                session.getIdentityMapAccessor().initializeIdentityMap(descriptor.getJavaClass());
            }
            session.setProperty(STATISTICS_PROPERTY, statistics);
        } catch (RuntimeException exception) {
            session.removeProperty(MANAGER_PROPERTY);
            manager.close();
            throw exception;
        }
    }

    /**
     * Закрывает менеджер и освобождает все кэши сессии.
     *
     * @param event событие закрытия сессии
     */
    @Override
    public void postLogout(SessionEvent event) {
        Session session = event.getSession();
        CacheManager manager = (CacheManager) session.getProperty(MANAGER_PROPERTY);
        try (manager) {
            session.removeProperty(STATISTICS_PROPERTY);
            session.removeProperty(MANAGER_PROPERTY);
        }
    }
}
