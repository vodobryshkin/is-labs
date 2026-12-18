package com.github.vodobryshkin.islab1.backend.datasource;

import jakarta.transaction.TransactionManager;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Objects;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.naming.InitialContext;
import javax.naming.NamingException;
import org.apache.commons.dbcp2.managed.BasicManagedDataSource;
import org.jboss.as.naming.ImmediateManagedReferenceFactory;
import org.jboss.as.naming.ServiceBasedNamingStore;
import org.jboss.as.naming.deployment.ContextNames;
import org.jboss.as.naming.service.BinderService;
import org.jboss.msc.service.ServiceActivator;
import org.jboss.msc.service.ServiceActivatorContext;
import org.jboss.msc.service.StartContext;
import org.jboss.msc.service.StartException;
import org.jboss.msc.service.StopContext;
import org.postgresql.xa.PGXADataSource;

/**
 * Публикует общий пул DBCP2 в JNDI на время развёртывания приложения в WildFly.
 */
public class DbcpDataSourceService extends BinderService implements ServiceActivator {
    private static final String DATA_SOURCE = "java:jboss/datasources/IsLab1DS";
    private static final String TRANSACTION_MANAGER = "java:jboss/TransactionManager";
    private static final Logger LOGGER = Logger.getLogger(DbcpDataSourceService.class.getName());

    private BasicManagedDataSource pool;

    /**
     * Создаёт службу для JNDI-имени источника данных из persistence.xml.
     */
    public DbcpDataSourceService() {
        super(DATA_SOURCE);
    }

    /**
     * Регистрирует службу с зависимостями от JNDI и менеджера транзакций WildFly.
     *
     * @param context контекст активации служб приложения
     */
    @Override
    public void activate(ServiceActivatorContext context) {
        ContextNames.BindInfo binding = ContextNames.bindInfoFor(DATA_SOURCE);
        var builder = context.getServiceTarget().addService(binding.getBinderServiceName(), this);
        builder.requires(ContextNames.bindInfoFor(TRANSACTION_MANAGER).getBinderServiceName());
        builder.addDependency(binding.getParentContextServiceName(), ServiceBasedNamingStore.class,
                getNamingStoreInjector());
        builder.install();
    }

    /**
     * Публикует пул, который включает соединения PostgreSQL в текущую транзакцию JTA.
     *
     * @param context контекст запуска службы
     * @throws StartException если менеджер транзакций недоступен или публикация не удалась
     */
    @Override
    public void start(StartContext context) throws StartException {
        PGXADataSource postgres = new PGXADataSource();
        postgres.setUrl(required("IS_LAB1_DB_URL"));
        postgres.setUser(required("IS_LAB1_DB_USER"));
        postgres.setPassword(required("IS_LAB1_DB_PASSWORD"));

        try {
            TransactionManager transactions = InitialContext.doLookup(TRANSACTION_MANAGER);
            pool = new BasicManagedDataSource();
            pool.setTransactionManager(transactions);
            pool.setXaDataSourceInstance(postgres);
            pool.setInitialSize(2);
            pool.setMinIdle(2);
            pool.setMaxIdle(4);
            pool.setMaxTotal(10);
            pool.setMaxWait(Duration.ofSeconds(5));
            pool.setDurationBetweenEvictionRuns(Duration.ofSeconds(30));
            pool.setTestOnBorrow(true);
            pool.setValidationQuery("SELECT 1");
            pool.setValidationQueryTimeout(Duration.ofSeconds(2));
            pool.setJmxName("islab1:type=DataSource,name=IsLab1DS");
            getManagedObjectInjector().inject(new ImmediateManagedReferenceFactory(pool));
            super.start(context);
        } catch (NamingException exception) {
            throw new StartException("Менеджер транзакций WildFly недоступен", exception);
        }
    }

    /**
     * Удаляет привязку JNDI и закрывает соединения при остановке или переразвёртывании WAR.
     *
     * @param context контекст остановки службы
     */
    @Override
    public void stop(StopContext context) {
        BasicManagedDataSource closingPool = pool;
        try (closingPool) {
            super.stop(context);
            getManagedObjectInjector().uninject();
        } catch (SQLException exception) {
            LOGGER.log(Level.WARNING, "Не удалось закрыть пул IsLab1DS", exception);
        }
    }

    private static String required(String variable) {
        return Objects.requireNonNull(System.getenv(variable), variable);
    }
}
