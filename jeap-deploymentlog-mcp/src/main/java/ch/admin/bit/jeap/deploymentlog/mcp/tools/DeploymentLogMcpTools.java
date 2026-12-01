package ch.admin.bit.jeap.deploymentlog.mcp.tools;

import ch.admin.bit.jeap.deploymentlog.domain.DeploymentState;
import ch.admin.bit.jeap.mcp.McpErrorCode;
import ch.admin.bit.jeap.mcp.McpToolException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.TransactionTimedOutException;

import java.util.function.Supplier;

import static ch.admin.bit.jeap.deploymentlog.mcp.tools.ToolErrorCodes.SOURCE_UNAVAILABLE;

/**
 * MCP tools reading the current deployment state and the deployment history from the Deployment Log.
 * <p>
 * The tools are deliberately open: the MCP endpoint accepts anonymous calls (see
 * {@code DeploymentLogMcpEnvironmentPostProcessor}), and every caller who can reach it may read the deployment state
 * and history of all systems. The jEAP MCP starter denies tools by default, so the open access is declared explicitly.
 */
@Component
@PreAuthorize("permitAll()")
@RequiredArgsConstructor
@Slf4j
public class DeploymentLogMcpTools {

    public static final String GET_DEPLOYED_VERSION = "get_deployed_version";
    public static final String GET_COMPONENTS = "get_components";
    public static final String FIND_DEPLOYMENTS = "find_deployments";

    static final int GET_COMPONENTS_DEFAULT_LIMIT = 100;
    static final int GET_COMPONENTS_MAX_LIMIT = 500;
    static final int FIND_DEPLOYMENTS_DEFAULT_LIMIT = 20;
    static final int FIND_DEPLOYMENTS_MAX_LIMIT = 100;
    static final long FIND_DEPLOYMENTS_MAX_OFFSET = 10_000;

    private static final String ENVIRONMENT_DESCRIPTION = """
            Name of the environment (stage), for example DEV, REF, ABN or PROD. Matched case-insensitively.""";
    private static final String SYSTEM_NAME_DESCRIPTION = """
            Name or alias of the system. System names are matched case-insensitively, aliases exactly.""";

    private final DeploymentLogQueries queries;
    private final DeploymentHistoryQueries historyQueries;

    @McpTool(name = GET_DEPLOYED_VERSION, title = "Get deployed version",
            description = """
                    Returns the version of a component (microservice) that is currently deployed on an environment \
                    (stage), with the time the deployment completed. Only successfully completed code deployments \
                    change the deployed version: deployments that are still running, that failed, or that only \
                    changed the configuration do not. status is DEPLOYED (version and deployedAt are set), \
                    UNDEPLOYED (the component was removed from the environment; undeployedAt is set) or \
                    NOT_DEPLOYED (no deployment of the component on the environment is recorded). Unknown systems, \
                    components and environments are reported as errors, never as NOT_DEPLOYED.""",
            annotations = @McpTool.McpAnnotations(title = "Get deployed version", readOnlyHint = true,
                    destructiveHint = false, idempotentHint = true, openWorldHint = false))
    public DeployedVersion getDeployedVersion(
            @McpToolParam(description = "Name of the component (microservice). Matched exactly, case-sensitive.")
            String componentName,
            @McpToolParam(description = ENVIRONMENT_DESCRIPTION)
            String environment,
            @McpToolParam(required = false, description = SYSTEM_NAME_DESCRIPTION
                    + " Only needed if a component with this name exists in several systems.")
            String systemName) {
        String component = ToolParameters.requiredName("componentName", componentName);
        String environmentName = ToolParameters.requiredName("environment", environment);
        String system = ToolParameters.optionalName("systemName", systemName);
        return fromSource(() -> queries.getDeployedVersion(component, environmentName, system));
    }

    @McpTool(name = GET_COMPONENTS, title = "List deployed components",
            description = """
                    Lists the components (microservices) deployed on an environment (stage) and/or of a system, with \
                    the currently deployed version per environment and the time the deployment completed. At least \
                    one of environment and systemName is required. Entries are ordered by system, component and \
                    environment staging order. The result is paginated: total is the number of all matching \
                    entries; while nextOffset is set, call again with offset=nextOffset to get the next page.""",
            annotations = @McpTool.McpAnnotations(title = "List deployed components", readOnlyHint = true,
                    destructiveHint = false, idempotentHint = true, openWorldHint = false))
    public ResultPage<DeployedComponent> getComponents(
            @McpToolParam(required = false, description = ENVIRONMENT_DESCRIPTION
                    + " Restricts the list to this environment.")
            String environment,
            @McpToolParam(required = false, description = SYSTEM_NAME_DESCRIPTION
                    + " Restricts the list to the components of this system.")
            String systemName,
            @McpToolParam(required = false, description = """
                    Also list components that have been undeployed from an environment (status UNDEPLOYED). \
                    Default false.""")
            Boolean includeUndeployed,
            @McpToolParam(required = false, description = "Number of entries to skip. Default 0.")
            Integer offset,
            @McpToolParam(required = false, description = "Maximum number of entries to return, 1 to "
                    + GET_COMPONENTS_MAX_LIMIT + ". Default " + GET_COMPONENTS_DEFAULT_LIMIT + ".")
            Integer limit) {
        String environmentName = ToolParameters.optionalName("environment", environment);
        String system = ToolParameters.optionalName("systemName", systemName);
        if (environmentName == null && system == null) {
            throw ToolParameters.invalid("Pass at least one of the parameters 'environment' and 'systemName'.");
        }
        long firstEntry = ToolParameters.offset(offset);
        int maxEntries = ToolParameters.limit(limit, GET_COMPONENTS_DEFAULT_LIMIT, GET_COMPONENTS_MAX_LIMIT);
        return fromSource(() -> queries.getComponents(environmentName, system, Boolean.TRUE.equals(includeUndeployed),
                firstEntry, maxEntries));
    }

    @McpTool(name = FIND_DEPLOYMENTS, title = "Find deployments",
            description = """
                    Searches the recorded deployments and undeployments of components (microservices) by system, \
                    component, environment (stage), version, Jira issue, time range and state, and so returns the \
                    deployment history, e.g. of a component on an environment or of a Jira issue across all \
                    environments. All given filters must match; at least one is required. Each entry has its \
                    version, environment, state, start and end time and the Jira issues of its changelog. Entries \
                    are ordered newest first by start time, then by deploymentId. The result is paginated: total \
                    is the number of all matching entries; while nextOffset is set, call again with \
                    offset=nextOffset. To keep the pages stable while new deployments are recorded, pass \
                    source.retrievedAt of the first page as 'to' in the following calls.""",
            annotations = @McpTool.McpAnnotations(title = "Find deployments", readOnlyHint = true,
                    destructiveHint = false, idempotentHint = true, openWorldHint = false))
    public ResultPage<FoundDeployment> findDeployments(
            @McpToolParam(required = false, description = SYSTEM_NAME_DESCRIPTION)
            String systemName,
            @McpToolParam(required = false, description = "Name of the component (microservice). Matched exactly, case-sensitive.")
            String componentName,
            @McpToolParam(required = false, description = ENVIRONMENT_DESCRIPTION)
            String environment,
            @McpToolParam(required = false, description = "Version of the component, matched exactly, e.g. 1.42.0.")
            String version,
            @McpToolParam(required = false, description = """
                    Jira issue key, e.g. JEAP-1234 (case-insensitive). Matches the deployments whose changelog \
                    contains the issue.""")
            String jiraIssue,
            @McpToolParam(required = false, description = """
                    Only deployments started at or after this time. ISO-8601 timestamp with offset, e.g. \
                    2026-09-01T00:00:00+02:00.""")
            String from,
            @McpToolParam(required = false, description = """
                    Only deployments started before this time (exclusive). ISO-8601 timestamp with offset, e.g. \
                    2026-10-01T00:00:00+02:00.""")
            String to,
            @McpToolParam(required = false, description = """
                    Only deployments in this state: STARTED (still running), SUCCESS, FAILURE or CANCELLED.""")
            DeploymentState state,
            @McpToolParam(required = false, description = "Number of entries to skip, at most "
                    + FIND_DEPLOYMENTS_MAX_OFFSET + ". Default 0.")
            Integer offset,
            @McpToolParam(required = false, description = "Maximum number of entries to return, 1 to "
                    + FIND_DEPLOYMENTS_MAX_LIMIT + ". Default " + FIND_DEPLOYMENTS_DEFAULT_LIMIT + ".")
            Integer limit) {
        DeploymentFilters filters = new DeploymentFilters(
                ToolParameters.optionalName("systemName", systemName),
                ToolParameters.optionalName("componentName", componentName),
                ToolParameters.optionalName("environment", environment),
                ToolParameters.optionalName("version", version),
                ToolParameters.jiraIssueKey("jiraIssue", jiraIssue),
                ToolParameters.timestamp("from", from),
                ToolParameters.timestamp("to", to),
                state);
        if (filters.isEmpty()) {
            throw ToolParameters.invalid("Pass at least one filter: systemName, componentName, environment, version, "
                    + "jiraIssue, from, to or state.");
        }
        if (filters.from() != null && filters.to() != null && !filters.from().isBefore(filters.to())) {
            throw ToolParameters.invalid("Parameter 'from' must be before 'to'.");
        }
        long firstEntry = ToolParameters.offset(offset, FIND_DEPLOYMENTS_MAX_OFFSET);
        int maxEntries = ToolParameters.limit(limit, FIND_DEPLOYMENTS_DEFAULT_LIMIT, FIND_DEPLOYMENTS_MAX_LIMIT);
        return fromSource(() -> historyQueries.findDeployments(filters, firstEntry, maxEntries));
    }

    /**
     * Tells failures to read the Deployment Log database apart from missing data and from unexpected errors. A
     * query cancelled at its timeout (see {@link QueryTimeouts}) is reported like an exceeded tool deadline.
     */
    private static <T> T fromSource(Supplier<T> query) {
        try {
            return query.get();
        } catch (QueryTimeoutException | TransactionTimedOutException e) {
            log.warn("A Deployment Log query exceeded its timeout during an MCP tool call", e);
            throw new McpToolException(McpErrorCode.TIMEOUT.name(),
                    "The query took too long. Narrow the filters and try again.");
        } catch (DataAccessException | TransactionException e) {
            log.warn("Reading the Deployment Log database failed during an MCP tool call", e);
            throw new McpToolException(SOURCE_UNAVAILABLE,
                    "The Deployment Log database is currently not available. The call can be retried later.");
        }
    }
}
