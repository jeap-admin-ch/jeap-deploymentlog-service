package ch.admin.bit.jeap.deploymentlog.mcp.tools;

import ch.admin.bit.jeap.mcp.McpToolException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionTimedOutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class DeploymentLogMcpToolsTest {

    private final DeploymentLogQueries queries = mock(DeploymentLogQueries.class);
    private final DeploymentLogMcpTools tools = new DeploymentLogMcpTools(queries);

    @Test
    void getDeployedVersion_passesTrimmedNamesAndNoSystem() {
        DeployedVersion expected = new DeployedVersion("system", "service", "DEV", DeploymentStatus.NOT_DEPLOYED,
                null, null, null, null, null);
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

        assertThatThrownBy(() -> tools.getComponents("DEV", null, null, null, null))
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
        tools.getComponents(null, "system", null, null, null);

        verify(queries).getComponents(null, "system", false, 0, DeploymentLogMcpTools.GET_COMPONENTS_DEFAULT_LIMIT);
    }

    @Test
    void getComponents_requiresAtLeastOneFilter() {
        assertThatThrownBy(() -> tools.getComponents(" ", null, true, 0, 10))
                .isInstanceOfSatisfying(McpToolException.class, e -> assertThat(e.getCode()).isEqualTo("INVALID_PARAMETER"));
        verifyNoInteractions(queries);
    }
}
