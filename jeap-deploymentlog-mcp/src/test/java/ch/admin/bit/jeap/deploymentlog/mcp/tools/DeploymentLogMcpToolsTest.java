package ch.admin.bit.jeap.deploymentlog.mcp.tools;

import ch.admin.bit.jeap.deploymentlog.domain.DeploymentState;
import ch.admin.bit.jeap.mcp.McpToolException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionTimedOutException;

import java.time.ZonedDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class DeploymentLogMcpToolsTest {

    private final DeploymentLogQueries queries = mock(DeploymentLogQueries.class);
    private final DeploymentHistoryQueries historyQueries = mock(DeploymentHistoryQueries.class);
    private final DeploymentLogMcpTools tools = new DeploymentLogMcpTools(queries, historyQueries);

    @Test
    void getDeployedVersion_passesTrimmedNamesAndNoSystem() {
        DeployedVersion expected = new DeployedVersion("system", "service", "DEV", DeploymentStatus.NOT_DEPLOYED,
                null, null, null, null);
        when(queries.getDeployedVersion("service", "DEV", null)).thenReturn(expected);

        assertThat(tools.getDeployedVersion(" service ", "DEV\t", "  ")).isSameAs(expected);
    }

    @Test
    void getDeployedVersion_reportsAFailingDatabaseAsSourceUnavailable() {
        when(queries.getDeployedVersion(any(), any(), any())).thenThrow(new DataAccessResourceFailureException("connection refused"));

        assertThatThrownBy(() -> tools.getDeployedVersion("service", "DEV", null))
                .isInstanceOfSatisfying(McpToolException.class, e -> {
                    assertThat(e.getCode()).isEqualTo("SOURCE_UNAVAILABLE");
                    assertThat(e.getMessage()).doesNotContain("connection refused");
                });
    }

    @Test
    void getComponents_reportsAFailingTransactionStartAsSourceUnavailable() {
        when(queries.getComponents(any(), any(), anyBoolean(), anyLong(), anyInt()))
                .thenThrow(new CannotCreateTransactionException("no connection"));

        assertThatThrownBy(() -> tools.getComponents("system", "DEV", null, null, null))
                .isInstanceOfSatisfying(McpToolException.class, e -> assertThat(e.getCode()).isEqualTo("SOURCE_UNAVAILABLE"));
    }

    @Test
    void getSystems_returnsTheSystemsOfTheQuery() {
        SystemList expected = SystemList.of(List.of(), null);
        when(queries.getSystems()).thenReturn(expected);

        assertThat(tools.getSystems()).isSameAs(expected);
    }

    @Test
    void getSystems_reportsAFailingDatabaseAsSourceUnavailable() {
        when(queries.getSystems()).thenThrow(new DataAccessResourceFailureException("connection refused"));

        assertThatThrownBy(tools::getSystems)
                .isInstanceOfSatisfying(McpToolException.class, e -> assertThat(e.getCode()).isEqualTo("SOURCE_UNAVAILABLE"));
    }

    @Test
    void queriesCancelledAtTheirTimeout_areReportedAsTimeout() {
        when(queries.getDeployedVersion(eq("slow"), any(), any())).thenThrow(new QueryTimeoutException("canceling statement"));
        when(queries.getDeployedVersion(eq("late"), any(), any())).thenThrow(new TransactionTimedOutException("deadline"));

        for (String component : new String[]{"slow", "late"}) {
            assertThatThrownBy(() -> tools.getDeployedVersion(component, "DEV", null))
                    .isInstanceOfSatisfying(McpToolException.class, e -> {
                        assertThat(e.getCode()).isEqualTo("TIMEOUT");
                        assertThat(e.getMessage()).contains("Narrow the filters");
                    });
        }
    }

    @Test
    void businessErrorsAndUnexpectedErrorsAreNotReportedAsSourceUnavailable() {
        when(queries.getDeployedVersion(eq("unknown"), any(), any())).thenThrow(new McpToolException("COMPONENT_NOT_FOUND", "msg"));
        when(queries.getDeployedVersion(eq("bug"), any(), any())).thenThrow(new IllegalStateException("bug"));

        assertThatThrownBy(() -> tools.getDeployedVersion("unknown", "DEV", null))
                .isInstanceOfSatisfying(McpToolException.class, e -> assertThat(e.getCode()).isEqualTo("COMPONENT_NOT_FOUND"));
        assertThatThrownBy(() -> tools.getDeployedVersion("bug", "DEV", null))
                .as("left to the starter, which reports it as INTERNAL_ERROR")
                .isExactlyInstanceOf(IllegalStateException.class);
    }

    @Test
    void getComponents_appliesTheDefaultPaging() {
        tools.getComponents(" system ", null, null, null, null);

        verify(queries).getComponents("system", null, false, 0, DeploymentLogMcpTools.GET_COMPONENTS_DEFAULT_LIMIT);
    }

    @Test
    void getComponents_passesTheEnvironmentFilter() {
        tools.getComponents("system", " dev ", true, 5, 10);

        verify(queries).getComponents("system", "dev", true, 5, 10);
    }

    @Test
    void getComponents_acceptsPagesOfUpTo200Entries() {
        tools.getComponents("system", null, null, null, 200);

        verify(queries).getComponents("system", null, false, 0, 200);
        assertInvalid(() -> tools.getComponents("system", null, null, null, 201), "between 1 and 200");
        verifyNoMoreInteractions(queries);
    }

    @Test
    void getComponents_requiresTheSystemName_evenWithAnEnvironment() {
        assertInvalid(() -> tools.getComponents(null, "DEV", true, 0, 10), "'systemName' is required");
        assertInvalid(() -> tools.getComponents(" ", "DEV", true, 0, 10), "'systemName' is required");
        verifyNoInteractions(queries);
    }

    @Test
    void findDeployments_passesTheValidatedFilters_withTheDefaultPaging() {
        tools.findDeployments(" jme ", "service", "dev", "1.2.3", "jeap-7486", "2026-09-01T00:00:00+02:00",
                "2026-10-01T00:00:00+02:00", DeploymentState.SUCCESS, null, null);

        verify(historyQueries).findDeployments(new DeploymentFilters("jme", "service", "dev", "1.2.3", "JEAP-7486",
                        ZonedDateTime.parse("2026-09-01T00:00:00+02:00"), ZonedDateTime.parse("2026-10-01T00:00:00+02:00"),
                        DeploymentState.SUCCESS),
                0, DeploymentLogMcpTools.FIND_DEPLOYMENTS_DEFAULT_LIMIT);
    }

    @Test
    void findDeployments_acceptsAnySingleFilter() {
        tools.findDeployments(null, null, null, null, null, null, null, DeploymentState.FAILURE, 20, 5);

        verify(historyQueries).findDeployments(new DeploymentFilters(null, null, null, null, null, null, null,
                DeploymentState.FAILURE), 20, 5);
    }

    @Test
    void findDeployments_rejectsInvalidCombinationsAndValues() {
        assertInvalid(() -> tools.findDeployments(null, " ", null, null, null, null, null, null, null, null), "at least one filter");
        assertInvalid(() -> tools.findDeployments(null, null, null, null, null, "2026-10-01T00:00:00+02:00",
                "2026-10-01T00:00:00+02:00", null, null, null), "'from' must be before 'to'");
        assertInvalid(() -> tools.findDeployments(null, null, null, null, "JEAP", null, null, null, null, null), "Jira issue key");
        assertInvalid(() -> tools.findDeployments(null, null, null, null, null, "yesterday", null, null, null, null), "ISO-8601");
        assertInvalid(() -> tools.findDeployments("jme", null, null, null, null, null, null, null, null, 101), "between 1 and 100");
        assertInvalid(() -> tools.findDeployments("jme", null, null, null, null, null, null, null, 10_001, null), "Narrow the filters");
        verifyNoInteractions(historyQueries);
    }

    @Test
    void findDeployments_reportsAFailingDatabaseAsSourceUnavailable() {
        when(historyQueries.findDeployments(any(), anyLong(), anyInt())).thenThrow(new DataAccessResourceFailureException("down"));

        assertThatThrownBy(() -> tools.findDeployments("jme", null, null, null, null, null, null, null, null, null))
                .isInstanceOfSatisfying(McpToolException.class, e -> assertThat(e.getCode()).isEqualTo("SOURCE_UNAVAILABLE"));
    }

    private static void assertInvalid(Runnable call, String messagePart) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(McpToolException.class, e -> {
            assertThat(e.getCode()).isEqualTo("INVALID_PARAMETER");
            assertThat(e.getMessage()).contains(messagePart);
        });
    }
}
