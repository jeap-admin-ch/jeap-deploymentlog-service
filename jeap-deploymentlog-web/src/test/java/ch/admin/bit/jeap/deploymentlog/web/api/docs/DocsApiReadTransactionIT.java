package ch.admin.bit.jeap.deploymentlog.web.api.docs;

import ch.admin.bit.jeap.db.tx.RetryOnDatabaseFailover;
import ch.admin.bit.jeap.db.tx.TransactionalReadReplica;
import ch.admin.bit.jeap.deploymentlog.domain.EnvironmentRepository;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class DocsApiReadTransactionIT extends DocsApiTestBase {

    @MockitoSpyBean
    private EnvironmentRepository environmentRepository;

    @Test
    void everyRead_isAReadReplicaTransactionRetriedAfterAFailover() {
        List<Method> reads = Arrays.stream(DocsApiReader.class.getDeclaredMethods())
                .filter(method -> Modifier.isPublic(method.getModifiers()))
                .toList();

        assertThat(reads).isNotEmpty().allSatisfy(method -> {
            assertThat(method.isAnnotationPresent(TransactionalReadReplica.class)).as(method.getName()).isTrue();
            assertThat(method.isAnnotationPresent(RetryOnDatabaseFailover.class)).as(method.getName()).isTrue();
        });
    }

    @Test
    void aReadInterruptedByAFailover_isRepeatedInANewReadOnlyTransaction() throws Exception {
        AtomicInteger attempts = new AtomicInteger();
        List<Boolean> readOnly = new ArrayList<>();
        doAnswer(invocation -> {
            readOnly.add(TransactionSynchronizationManager.isCurrentTransactionReadOnly());
            if (attempts.incrementAndGet() == 1) {
                throw new DataAccessResourceFailureException("failover", new FailoverSuccessSQLException());
            }
            return invocation.callRealMethod();
        }).when(environmentRepository).findAll();

        // The first read throws; without the retry the request would fail
        mockMvc.perform(get("/docs-api/environments").with(authentication(tokenWithDocumentationRead())))
                .andExpect(status().isOk());

        // The staging resolver reads the environments as well, so the read takes more than one call per attempt
        assertThat(attempts.get()).isGreaterThan(1);
        assertThat(readOnly).containsOnly(true);
    }

    /**
     * Named like the AWS JDBC wrapper's exception after a successful failover, which the jEAP retry recognizes by
     * name and SQL state.
     */
    private static final class FailoverSuccessSQLException extends SQLException {
        FailoverSuccessSQLException() {
            super("The active SQL connection has changed due to a connection failure", "08S02");
        }
    }
}
