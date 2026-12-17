package com.github.vodobryshkin.islab1.backend.cache;

import static org.assertj.core.api.Assertions.assertThat;

import com.github.vodobryshkin.islab1.backend.domain.Coordinates;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.Persistence;
import java.util.List;
import org.eclipse.persistence.jpa.JpaEntityManagerFactory;
import org.ehcache.Cache;
import org.ehcache.CacheManager;
import org.ehcache.core.spi.service.StatisticsService;
import org.ehcache.core.statistics.CacheStatistics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Проверяет работу L2 через независимые контексты EclipseLink и транзакции БД.
 */
class EhcacheIdentityMapTest {
    private EntityManagerFactory factory;
    private Cache<Object, Object> coordinatesCache;
    private Long id;

    @BeforeEach
    void createFactoryAndCoordinates() {
        factory = Persistence.createEntityManagerFactory("ehcache-test");
        @SuppressWarnings("PMD.CloseResource")
        CacheManager manager = (CacheManager) factory.unwrap(JpaEntityManagerFactory.class)
                .getServerSession().getProperty(EhcacheSessionListener.MANAGER_PROPERTY);
        coordinatesCache = manager.getCache("Coordinates", Object.class, Object.class);
        try (EntityManager context = factory.createEntityManager()) {
            context.getTransaction().begin();
            Coordinates coordinates = new Coordinates(null, 10, 20L);
            context.persist(coordinates);
            context.getTransaction().commit();
            id = coordinates.getId();
        }
    }

    @AfterEach
    void closeFactory() {
        factory.close();
    }

    @Test
    void counts_misses_on_cold_read_and_hits_on_repeated_read() {
        StatisticsService service = (StatisticsService) factory.unwrap(JpaEntityManagerFactory.class)
                .getServerSession().getProperty(EhcacheSessionListener.STATISTICS_PROPERTY);
        CacheStatistics statistics = service.getCacheStatistics("Coordinates");
        coordinatesCache.remove(id);
        long initialMisses = statistics.getCacheMisses();

        readCoordinates();
        long coldMisses = statistics.getCacheMisses();
        long coldHits = statistics.getCacheHits();
        readCoordinates();

        assertThat(List.of(coldMisses - initialMisses, statistics.getCacheHits() - coldHits))
                .allMatch(delta -> delta > 0);
    }

    @Test
    void reads_database_again_after_direct_ehcache_eviction() {
        Coordinates original = readCoordinates();
        try (EntityManager writer = factory.createEntityManager()) {
            writer.getTransaction().begin();
            writer.createNativeQuery("UPDATE coordinates SET x = 30 WHERE coordinates_id = ?")
                    .setParameter(1, id).executeUpdate();
            writer.getTransaction().commit();
        }

        int cached = readCoordinates().getX();
        coordinatesCache.remove(id);
        int reloaded = readCoordinates().getX();

        assertThat(List.of(original.getX(), cached, reloaded)).containsExactly(10, 10, 30);
    }

    @Test
    void flush_then_rollback_preserves_committed_values() {
        try (EntityManager writer = factory.createEntityManager()) {
            writer.getTransaction().begin();
            writer.find(Coordinates.class, id).setX(50);
            writer.flush();
            writer.getTransaction().rollback();
        }

        assertThat(readCoordinates().getX()).isEqualTo(10);
    }

    @Test
    void independent_reader_sees_update_only_after_commit() {
        int duringUpdate;
        try (EntityManager writer = factory.createEntityManager()) {
            writer.getTransaction().begin();
            writer.find(Coordinates.class, id).setX(50);
            writer.flush();
            duringUpdate = readCoordinates().getX();
            writer.getTransaction().commit();
        }

        int afterCommit = readCoordinates().getX();

        assertThat(List.of(duringUpdate, afterCommit)).containsExactly(10, 50);
    }

    @Test
    void jpa_eviction_removes_the_entity_from_ehcache() {
        readCoordinates();
        boolean present = coordinatesCache.containsKey(id);

        factory.getCache().evict(Coordinates.class, id);

        assertThat(List.of(present, coordinatesCache.containsKey(id))).containsExactly(true, false);
    }

    private Coordinates readCoordinates() {
        try (EntityManager context = factory.createEntityManager()) {
            return context.find(Coordinates.class, id);
        }
    }
}
