package ch.admin.bit.jeap.deploymentlog.mcp;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.core.env.Environment;

/**
 * Publishes the Deployment Log tools on the MCP endpoint of the jEAP MCP starter. Active as soon as this module is on
 * the classpath; the server defaults are contributed by {@link DeploymentLogMcpEnvironmentPostProcessor}.
 */
@AutoConfiguration
@ComponentScan
class DeploymentLogMcpConfig {

    DeploymentLogMcpConfig(Environment environment) {
        SemanticAuthorizationCheck.verify(environment);
    }
}
