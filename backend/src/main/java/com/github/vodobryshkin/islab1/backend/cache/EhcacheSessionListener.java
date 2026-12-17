package com.github.vodobryshkin.islab1.backend.cache;

import java.net.MalformedURLException;
import java.net.URL;
import java.nio.file.Path;
import java.util.Objects;
import org.eclipse.persistence.sessions.Session;
import org.eclipse.persistence.sessions.SessionEvent;
import org.eclipse.persistence.sessions.SessionEventAdapter;
import org.ehcache.CacheManager;
import org.ehcache.config.builders.CacheManagerBuilder;
import org.ehcache.xml.XmlConfiguration;

/**
 * Управляет менеджером Ehcache в течение жизни общей сессии EclipseLink.
 * Путь к внешнему XML задаётся свойством JVM {@code islab1.ehcache.config}.
 */
public class EhcacheSessionListener extends SessionEventAdapter {
    static final String MANAGER_PROPERTY = CacheManager.class.getName();

    /**
     * Создаёт менеджер из внешнего XML или ресурса приложения и сохраняет его в сессии.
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
        // Менеджер принадлежит сессии и закрывается в postLogout.
        @SuppressWarnings("PMD.CloseResource")
        CacheManager manager = CacheManagerBuilder.newCacheManager(config);
        manager.init();
        event.getSession().setProperty(MANAGER_PROPERTY, manager);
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
            session.removeProperty(MANAGER_PROPERTY);
        }
    }
}
