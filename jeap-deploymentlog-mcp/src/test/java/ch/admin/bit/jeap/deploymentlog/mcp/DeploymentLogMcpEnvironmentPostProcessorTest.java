package ch.admin.bit.jeap.deploymentlog.mcp;

import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;

class DeploymentLogMcpEnvironmentPostProcessorTest {

    private final DeploymentLogMcpEnvironmentPostProcessor postProcessor = new DeploymentLogMcpEnvironmentPostProcessor();

    @Test
    void contributesTheServerDefaults() {
        MockEnvironment environment = new MockEnvironment();

        postProcessor.postProcessEnvironment(environment, new SpringApplication());

        assertThat(environment.getProperty("spring.ai.mcp.server.type")).isEqualTo("SYNC");
        assertThat(environment.getProperty("spring.ai.mcp.server.protocol")).isEqualTo("STATELESS");
        assertThat(environment.getProperty("spring.ai.mcp.server.stateless.mcp-endpoint")).isEqualTo("/mcp");
        assertThat(environment.getProperty("spring.ai.mcp.server.name")).isEqualTo("deploymentlog");
        assertThat(environment.getProperty("spring.ai.mcp.server.instructions"))
                .contains("get_systems", "get_components", "get_deployed_version", "find_deployments");
        assertThat(environment.getProperty("jeap.mcp.tools.get_deployed_version.timeout")).isEqualTo("5s");
        assertThat(environment.getProperty("jeap.mcp.tools.get_systems.timeout")).isEqualTo("5s");
    }

    @Test
    void opensTheEndpointToAnonymousCallers() {
        MockEnvironment environment = new MockEnvironment();

        postProcessor.postProcessEnvironment(environment, new SpringApplication());

        assertThat(environment.getProperty("jeap.mcp.security.anonymous-access", Boolean.class)).isTrue();
    }

    @Test
    void protectsTheConnectionPoolAndCancelsSlowQueries() {
        MockEnvironment environment = new MockEnvironment();

        postProcessor.postProcessEnvironment(environment, new SpringApplication());

        assertThat(environment.getProperty("jeap.mcp.limits.max-concurrent-calls", Integer.class)).isEqualTo(4);
        assertThat(environment.getProperty("jeap.mcp.tools.get_components.max-concurrent-calls", Integer.class)).isEqualTo(2);
        assertThat(environment.getProperty("jeap.mcp.tools.find_deployments.max-concurrent-calls", Integer.class)).isEqualTo(2);
        assertThat(environment.getProperty("jeap.mcp.tools.find_deployments.timeout")).isEqualTo("10s");
        assertThat(environment.getProperty("jeap.deploymentlog.mcp.query-timeout-seconds", Integer.class))
                .as("below the shortest tool timeout of 5s").isEqualTo(4);
    }

    @Test
    void theInstanceConfigurationWins() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("spring.ai.mcp.server.name", "deploymentlog-jme")
                .withProperty("jeap.mcp.tools.get_components.timeout", "3s");

        postProcessor.postProcessEnvironment(environment, new SpringApplication());
        postProcessor.postProcessEnvironment(environment, new SpringApplication());

        assertThat(environment.getProperty("spring.ai.mcp.server.name")).isEqualTo("deploymentlog-jme");
        assertThat(environment.getProperty("jeap.mcp.tools.get_components.timeout")).isEqualTo("3s");
        assertThat(environment.getPropertySources().stream()
                .filter(source -> source.getName().equals(DeploymentLogMcpEnvironmentPostProcessor.PROPERTY_SOURCE_NAME)))
                .as("added once").hasSize(1);
    }
}
