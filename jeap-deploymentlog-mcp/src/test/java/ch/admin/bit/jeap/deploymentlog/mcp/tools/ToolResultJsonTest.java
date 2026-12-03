package ch.admin.bit.jeap.deploymentlog.mcp.tools;

import ch.admin.bit.jeap.deploymentlog.domain.DeploymentState;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentType;
import org.junit.jupiter.api.Test;
import org.springframework.ai.util.JsonHelper;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The tool results as Spring AI writes them: its tool callback serializes the return value of an {@code @McpTool}
 * method with a {@code new JsonHelper()} (Spring AI's JVM-wide default mapper), not with the mapper of the
 * application, so only the annotations of the result records decide which fields are written. This test uses a
 * {@link JsonHelper} created the same way.
 */
class ToolResultJsonTest {

    private static final OffsetDateTime TIME = OffsetDateTime.parse("2026-11-30T09:12:44+01:00");
    private static final Source SOURCE = new Source("deploymentlog", TIME);

    private final JsonHelper json = new JsonHelper();

    @Test
    void deployedVersion_leavesOutTheFieldsWithoutAValue() {
        DeployedVersion notDeployed = DeployedVersion.of(DeployedComponent.notDeployed("jme", "service", "DEV"), SOURCE);
        DeployedVersion deployed = new DeployedVersion("jme", "service", "DEV", DeploymentStatus.DEPLOYED, "1.0.0",
                TIME, null, SOURCE);

        assertThat(json.toJson(notDeployed))
                .doesNotContain("null", "version", "deployedAt", "undeployedAt")
                .contains("\"status\":\"NOT_DEPLOYED\"");
        assertThat(json.toJson(deployed))
                .doesNotContain("null", "undeployedAt", "deploymentId")
                .contains("\"version\":\"1.0.0\"");
    }

    @Test
    void componentsPage_givesTheFiltersFirst_andHasNoNextOffsetOnTheLastPage() {
        ComponentFilters filters = new ComponentFilters("jme", "DEV", null);
        ResultPage<DeployedComponent, ComponentFilters> lastPage = ResultPage.of(filters,
                List.of(new DeployedComponent("jme", "service", "DEV", DeploymentStatus.UNDEPLOYED, null, null, TIME)
                        .withoutFilteredFields(filters)),
                1, 0, 10, SOURCE);

        assertThat(json.toJson(lastPage))
                .startsWith("{\"filters\":{\"systemName\":\"jme\",\"environment\":\"DEV\"},\"items\":[{\"componentName\":\"service\",")
                .doesNotContain("null", "nextOffset", "includeUndeployed", "\"version\"", "\"deployedAt\"")
                .contains("\"undeployedAt\"", "\"total\":1");
    }

    @Test
    void deploymentsPage_echoesOnlyTheGivenFilters() {
        DeploymentFilters filters = new DeploymentFilters("jme", null, "DEV", null, "JEAP-1",
                TIME.toZonedDateTime(), null, DeploymentState.SUCCESS);
        FoundDeployment found = new FoundDeployment("d1", "jme", "service", "DEV", "1.0.0", DeploymentState.SUCCESS,
                false, List.of(DeploymentType.CODE), TIME, TIME, "user", List.of("JEAP-1"), "0.9.0");

        assertThat(json.toJson(ResultPage.of(filters, List.of(found.withoutFilteredFields(filters)), 1, 0, 20, SOURCE)))
                .contains("\"filters\":{\"systemName\":\"jme\",\"environment\":\"DEV\",\"jiraIssue\":\"JEAP-1\",\"from\":\"2026-11-30T09:12:44+01:00\",\"state\":\"SUCCESS\"}")
                .contains("\"items\":[{\"deploymentId\":\"d1\",\"componentName\":\"service\",\"version\":\"1.0.0\",\"undeployment\":false")
                .doesNotContain("null", "empty");
    }

    @Test
    void runningDeployment_hasNoEndTime() {
        FoundDeployment running = new FoundDeployment("d1", "jme", "service", "DEV", "1.0.0", DeploymentState.STARTED,
                false, List.of(DeploymentType.CODE), TIME, null, "user", List.of(), null);

        assertThat(json.toJson(running))
                .doesNotContain("null", "endedAt", "comparedToVersion")
                .contains("\"jiraIssueKeys\":[]");
    }

    @Test
    void system_leavesOutEmptyAliasesAndCounts_andKeepsTheStagingOrder() {
        Map<String, Long> deployedComponents = new LinkedHashMap<>();
        deployedComponents.put("DEV", 5L);
        deployedComponents.put("PROD", 3L);
        SystemList systems = SystemList.of(List.of(
                new SystemOverview("jme", List.of("JME-ALIAS"), deployedComponents),
                new SystemOverview("retired", List.of(), Map.of())), SOURCE);

        assertThat(json.toJson(systems))
                .doesNotContain("null")
                .contains("{\"name\":\"jme\",\"aliases\":[\"JME-ALIAS\"],\"deployedComponents\":{\"DEV\":5,\"PROD\":3}}")
                .contains("{\"name\":\"retired\"}")
                .contains("\"total\":2");
    }
}
