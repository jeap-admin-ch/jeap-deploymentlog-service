package ch.admin.bit.jeap.deploymentlog.web.api.docs;

import org.hibernate.resource.jdbc.spi.StatementInspector;

import java.util.concurrent.Callable;

/**
 * Counts the SQL statements Hibernate prepares on the calling thread, so that work running on other threads at the
 * same time - the digests, the documentation generation - is not counted. Registered for the tests in
 * {@code application.yml} ({@code hibernate.session_factory.statement_inspector}); statements of a
 * {@code JdbcTemplate} are not seen.
 */
public class StatementCounter implements StatementInspector {

    private static final ThreadLocal<long[]> COUNT = new ThreadLocal<>();

    /**
     * @return the statements Hibernate prepared on this thread while {@code work} ran
     */
    static long statementsOf(Callable<?> work) throws Exception {
        long[] count = {0};
        COUNT.set(count);
        try {
            work.call();
            return count[0];
        } finally {
            COUNT.remove();
        }
    }

    @Override
    public String inspect(String sql) {
        long[] count = COUNT.get();
        if (count != null) {
            count[0]++;
        }
        return sql;
    }
}
