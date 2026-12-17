package com.github.vodobryshkin.islab1.backend.cache;

import jakarta.annotation.Priority;
import jakarta.interceptor.AroundInvoke;
import jakarta.interceptor.Interceptor;
import jakarta.interceptor.InvocationContext;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.PersistenceUnit;
import java.util.logging.Logger;
import org.eclipse.persistence.jpa.JpaEntityManagerFactory;
import org.ehcache.core.spi.service.StatisticsService;
import org.ehcache.core.statistics.CacheStatistics;

/**
 * Выводит в журнал суммарные попадания и промахи Ehcache с начала работы приложения.
 */
@Interceptor
@LogCacheStatistics("")
@Priority(Interceptor.Priority.APPLICATION)
public class CacheStatisticsInterceptor {
    private static final Logger LOGGER = Logger.getLogger("islab1.cache.l2");

    @PersistenceUnit(unitName = "is-lab1")
    private EntityManagerFactory factory;

    /**
     * Вызывает метод и при включённом логировании читает счётчики выбранного кэша.
     *
     * @param context вызов метода репозитория
     * @return результат вызванного метода
     * @throws Exception исключение вызванного метода
     */
    @AroundInvoke
    @SuppressWarnings("PMD.SignatureDeclareThrowsException")
    Object logStatistics(InvocationContext context) throws Exception {
        Object result = context.proceed();
        LOGGER.fine(() -> {
            LogCacheStatistics binding = context.getMethod()
                    .getAnnotation(LogCacheStatistics.class);
            if (binding == null) {
                binding = context.getTarget().getClass().getAnnotation(LogCacheStatistics.class);
            }
            String alias = binding.value();
            StatisticsService service = (StatisticsService) factory
                    .unwrap(JpaEntityManagerFactory.class).getServerSession()
                    .getProperty(EhcacheSessionListener.STATISTICS_PROPERTY);
            CacheStatistics statistics = service.getCacheStatistics(alias);
            return "L2 cache=" + alias + " hits=" + statistics.getCacheHits()
                    + " misses=" + statistics.getCacheMisses();
        });
        return result;
    }
}
