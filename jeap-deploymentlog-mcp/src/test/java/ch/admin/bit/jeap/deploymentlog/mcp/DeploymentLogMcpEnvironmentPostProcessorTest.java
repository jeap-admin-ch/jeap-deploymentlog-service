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
        assertThat(environment.getProperty("spring.ai.mcp.server.instructions")).contains("get_deployed_version", "get_components");
        assertThat(environment.getProperty("jeap.mcp.tools.get_deployed_version.timeout")).isEqualTo("5s");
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
