package ch.admin.bit.jeap.deploymentlog.mcp.tools;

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
 * MCP tools reading the current deployment state from the Deployment Log.
 * <p>
 * Function authorization: the semantic role {@code <system-name>_@deployment_#read}. There is deliberately no data
 * authorization per system: like the REST read API, every caller with the role may read the deployment state of all
 * systems.
 */
@Component
@PreAuthorize("hasRole('deployment', 'read')")
@RequiredArgsConstructor
@Slf4j
public class DeploymentLogMcpTools {

    public static final String GET_DEPLOYED_VERSION = "get_deployed_version";
    public static final String GET_COMPONENTS = "get_components";

    static final int GET_COMPONENTS_DEFAULT_LIMIT = 100;
    static final int GET_COMPONENTS_MAX_LIMIT = 500;

    private static final String ENVIRONMENT_DESCRIPTION = """
            Name of the environment (stage), for example DEV, REF, ABN or PROD. Matched case-insensitively.""";
    private static final String SYSTEM_NAME_DESCRIPTION = """
            Name or alias of the system. System names are matched case-insensitively, aliases exactly.""";

    private final DeploymentLogQueries queries;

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
