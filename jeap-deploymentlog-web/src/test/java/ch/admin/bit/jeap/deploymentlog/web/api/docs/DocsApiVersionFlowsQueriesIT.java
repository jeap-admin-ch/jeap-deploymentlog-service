package ch.admin.bit.jeap.deploymentlog.web.api.docs;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.ZoneId;
import java.time.ZonedDateTime;

import static ch.admin.bit.jeap.deploymentlog.web.api.docs.StatementCounter.statementsOf;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * The version flows of a system list every code deployment of its components, with their final deployment
 * environments and the Jira issues of their changelogs. Loading these one deployment at a time would make a request
 * for a system with many deployments one query per deployment and association. They are loaded with each
 * component's deployments, so the number of queries does not grow with the deployments.
 */
class DocsApiVersionFlowsQueriesIT extends DocsApiTestBase {

    private static final ZonedDateTime T0 = ZonedDateTime.of(2026, 10, 20, 10, 0, 0, 0, ZoneId.of("UTC"));
    private static final String[] COMPONENTS = {"order-service", "order-ui"};
    private static final String[] ENVIRONMENTS = {"DEV", "PROD"};

    @Autowired
    private DocsApiReader reader;

    @Test
    void theQueries_doNotGrowWithTheDeployments() throws Exception {
        String system = uniqueName("orders");
        recordVersions(system, 1, 1);
        long forOneVersion = statementsOf(() -> readTheVersionFlows(system));

        recordVersions(system, 2, 20);
        long forTwentyVersions = statementsOf(() -> readTheVersionFlows(system));

        assertThat(forTwentyVersions).isEqualTo(forOneVersion);
    }

    private void recordVersions(String system, int first, int last) throws Exception {
        for (int version = first; version <= last; version++) {
            for (String component : COMPONENTS) {
                for (String environment : ENVIRONMENTS) {
                    recordDeploymentWithoutAwaiting(TestDeployment.of(system, component, "1." + version + ".0",
                                    environment, T0.plusHours(version))
                            .withJiraIssueKeys("ORD-" + version, "ORD-" + (version + 1)));
                }
            }
        }
        awaitDigests();
    }

    private Object readTheVersionFlows(String system) throws Exception {
        assertThat(reader.readVersionFlows(system).components()).hasSize(COMPONENTS.length);
        return null;
    }
}
