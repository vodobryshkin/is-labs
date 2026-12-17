package com.github.vodobryshkin.islab1.backend.cache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.eclipse.persistence.sessions.DatabaseLogin;
import org.eclipse.persistence.sessions.Project;
import org.eclipse.persistence.sessions.Session;
import org.ehcache.CacheManager;
import org.ehcache.Status;
import org.ehcache.xml.exceptions.XmlConfigurationException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

/**
 * Проверяет выбор XML и время жизни кэшей в сессии EclipseLink.
 */
@ResourceLock(Resources.SYSTEM_PROPERTIES)
class EhcacheSessionListenerTest {
    private static final String CONFIG_PROPERTY = "islab1.ehcache.config";

    private final Session session = new Project(new DatabaseLogin()).createServerSession();
    private String previousPath;

    @BeforeEach
    void configureSession() {
        previousPath = System.clearProperty(CONFIG_PROPERTY);
        session.getEventManager().addListener(new EhcacheSessionListener());
    }

    @AfterEach
    void closeSession() {
        try {
            session.getEventManager().postLogout(session);
        } finally {
            if (previousPath == null) {
                System.clearProperty(CONFIG_PROPERTY);
            } else {
                System.setProperty(CONFIG_PROPERTY, previousPath);
            }
        }
    }

    @Test
    void opens_all_entity_caches() {
        session.getEventManager().postLogin(session);

        assertThat(manager().getRuntimeConfiguration().getCacheConfigurations().keySet()).containsExactlyInAnyOrder(
                "Address", "Coordinates", "Location", "Organization", "Person", "User", "ImportOperation", "Worker");
    }

    @Test
    @SuppressWarnings("PMD.CloseResource") // Менеджер закрывает обработчик postLogout.
    void closes_manager_on_logout() {
        session.getEventManager().postLogin(session);
        CacheManager current = manager();

        session.getEventManager().postLogout(session);

        assertThat(current.getStatus()).isEqualTo(Status.UNINITIALIZED);
    }

    @Test
    void loads_external_configuration(@TempDir Path directory) throws IOException {
        Path external = Files.writeString(directory.resolve("external.xml"),
                """
                <config xmlns="http://www.ehcache.org/v3">
                    <cache alias="external"><heap unit="entries">7</heap></cache>
                </config>
                """);
        System.setProperty(CONFIG_PROPERTY, external.toString());

        session.getEventManager().postLogin(session);

        assertThat(manager().getRuntimeConfiguration().getCacheConfigurations()).containsOnlyKeys("external");
    }

    @Test
    void rejects_missing_external_file(@TempDir Path directory) {
        System.setProperty(CONFIG_PROPERTY, directory.resolve("missing.xml").toString());

        assertThatThrownBy(() -> session.getEventManager().postLogin(session))
                .isInstanceOf(XmlConfigurationException.class);
    }

    private CacheManager manager() {
        return (CacheManager) session.getProperty(EhcacheSessionListener.MANAGER_PROPERTY);
    }
}
