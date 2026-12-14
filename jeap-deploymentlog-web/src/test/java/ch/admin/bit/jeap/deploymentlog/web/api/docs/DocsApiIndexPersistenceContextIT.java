package ch.admin.bit.jeap.deploymentlog.web.api.docs;

import jakarta.persistence.EntityManager;
import org.hibernate.Session;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Locale;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The indexes compute every resource they list. Within one persistence context, every entity they load - every code
 * deployment on the stages of the version flows, every deployment naming a Jira issue - would stay in memory until the
 * transaction ends. They compute one system and one Jira project at a time and clear the persistence context after
 * each, so they leave nothing in it.
 */
class DocsApiIndexPersistenceContextIT extends DocsApiTestBase {

    private static final ZonedDateTime T0 = ZonedDateTime.of(2026, 10, 20, 10, 0, 0, 0, ZoneId.of("UTC"));

    @Autowired
    private DocsApiIndexComputation computation;
    @Autowired
    private EntityManager entityManager;
    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    void theIndexes_leaveNoEntityInThePersistenceContext() throws Exception {
        for (String system : new String[]{uniqueName("orders"), uniqueName("shipping")}) {
            for (String environment : new String[]{"DEV", "PROD"}) {
                recordDeployment(TestDeployment.of(system, "service", "1.0.0", environment, T0)
                        .withJiraIssueKeys(system.substring(0, 4).toUpperCase(Locale.ROOT) + "-1"));
            }
        }

        assertThat(entitiesLeftBy(computation::buildSystemIndex)).isZero();
        assertThat(entitiesLeftBy(computation::buildJiraProjectIndex)).isZero();
    }

    /**
     * @return the entities in the persistence context right after the computation, before its transaction ends
     */
    private int entitiesLeftBy(Supplier<?> computeIndex) {
        TransactionTemplate readOnly = new TransactionTemplate(transactionManager);
        readOnly.setReadOnly(true);
        return readOnly.execute(_ -> {
            assertThat(computeIndex.get()).isNotNull();
            return entityManager.unwrap(Session.class).getStatistics().getEntityCount();
        });
    }
}
