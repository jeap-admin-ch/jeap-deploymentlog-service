package ch.admin.bit.jeap.deploymentlog.mcp;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Contributes the MCP server defaults of the Deployment Log with the lowest precedence, so an instance can still
 * override each of them. This is done as an environment post processor rather than a {@code @PropertySource}
 * because Spring AI selects its transport auto-configuration by a condition on
 * {@code spring.ai.mcp.server.protocol}, which is evaluated before a {@code @PropertySource} would be loaded.
 */
public class DeploymentLogMcpEnvironmentPostProcessor implements EnvironmentPostProcessor {

    static final String PROPERTY_SOURCE_NAME = "deploymentlogMcpDefaults";

    static final String SERVER_NAME = "deploymentlog";

    private static final String INSTRUCTIONS = """
            Deployment Log: records which version of which component (microservice) of which system is deployed on \
            which environment (stage), and the history of all deployments. Use get_systems to find a system (its name \
            and aliases) and how many components it has deployed per environment, get_components to list the \
            components of a system with their deployed versions, get_deployed_version for the version of one \
            component on one environment, and find_deployments to search the deployments, e.g. the history of a \
            component or the deployments of a Jira issue. Only successfully completed code deployments change the \
            deployed version.""";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        if (!environment.getPropertySources().contains(PROPERTY_SOURCE_NAME)) {
            environment.getPropertySources().addLast(new MapPropertySource(PROPERTY_SOURCE_NAME, defaults()));
        }
    }

    static Map<String, Object> defaults() {
        Map<String, Object> defaults = new LinkedHashMap<>();
        defaults.put("spring.ai.mcp.server.name", SERVER_NAME);
        String version = DeploymentLogMcpEnvironmentPostProcessor.class.getPackage().getImplementationVersion();
        if (version != null) {
            defaults.put("spring.ai.mcp.server.version", version);
        }
        defaults.put("spring.ai.mcp.server.instructions", INSTRUCTIONS);
        // The jEAP MCP starter only supports a SYNC, STATELESS server
        defaults.put("spring.ai.mcp.server.type", "SYNC");
        defaults.put("spring.ai.mcp.server.protocol", "STATELESS");
        defaults.put("spring.ai.mcp.server.stateless.mcp-endpoint", "/mcp");
        defaults.put("spring.ai.mcp.server.annotation-scanner.enabled", "true");
        // Only tools are offered
        defaults.put("spring.ai.mcp.server.capabilities.resource", "false");
        defaults.put("spring.ai.mcp.server.capabilities.prompt", "false");
        defaults.put("spring.ai.mcp.server.capabilities.completion", "false");
        // The tools are open (@PreAuthorize("permitAll()")): no token is needed, and the instance does not have to be
        // a jEAP OAuth2 resource server
        defaults.put("jeap.mcp.security.anonymous-access", "true");
        defaults.put("jeap.mcp.tools.get_deployed_version.timeout", "5s");
        defaults.put("jeap.mcp.tools.get_components.timeout", "10s");
        defaults.put("jeap.mcp.tools.find_deployments.timeout", "10s");
        defaults.put("jeap.mcp.tools.get_systems.timeout", "5s");
        // Each tool call holds a database connection; stay well below the connection pool (10 by default) shared
        // with the REST API recording the deployments
        defaults.put("jeap.mcp.limits.max-concurrent-calls", "4");
        defaults.put("jeap.mcp.tools.get_components.max-concurrent-calls", "2");
        defaults.put("jeap.mcp.tools.find_deployments.max-concurrent-calls", "2");
        // Below the tool timeouts, so the database cancels a slow query before the starter gives up on the call
        defaults.put("jeap.deploymentlog.mcp.query-timeout-seconds", "4");
        return defaults;
    }
}
