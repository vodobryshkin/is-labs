import com.sun.tools.attach.VirtualMachine;
import javax.management.ObjectName;
import javax.management.remote.JMXConnectorFactory;
import javax.management.remote.JMXServiceURL;

/**
 * Читает счётчики DBCP2 из локальной JVM WildFly через JMX.
 */
final class PoolStatistics {
    private PoolStatistics() {
    }

    /**
     * Выводит число выдач, возвратов, занятых и свободных соединений.
     *
     * @param args PID процесса WildFly, запущенного тем же пользователем
     * @throws Exception если JVM недоступна или пул ещё не зарегистрирован
     */
    public static void main(String[] args) throws Exception {
        VirtualMachine server = VirtualMachine.attach(args[0]);
        String address;
        try {
            address = server.startLocalManagementAgent();
        } finally {
            server.detach();
        }

        ObjectName pool = new ObjectName(
                "islab1:type=DataSource,name=IsLab1DS,connectionpool=connections");
        String[] counters = {"BorrowedCount", "ReturnedCount", "NumActive", "NumIdle",
                "DestroyedByBorrowValidationCount"};
        try (var client = JMXConnectorFactory.connect(new JMXServiceURL(address))) {
            var beans = client.getMBeanServerConnection();
            for (String counter : counters) {
                System.out.printf("%s=%s%n", counter, beans.getAttribute(pool, counter));
            }
        }
    }
}
