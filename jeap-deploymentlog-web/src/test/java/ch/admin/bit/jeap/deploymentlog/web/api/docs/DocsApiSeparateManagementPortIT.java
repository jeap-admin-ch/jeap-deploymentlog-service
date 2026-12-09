package ch.admin.bit.jeap.deploymentlog.web.api.docs;

import org.junit.jupiter.api.Test;
import org.springdoc.core.models.GroupedOpenApi;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.TestPropertySource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Instances that serve the actuator on a port of its own (e.g. on RHOS) start with the docs API. There, springdoc's
 * actuator configuration fetches every {@code GroupedOpenApi} bean in a bean factory post-processor, before
 * constructor injection is available - the docs API group must not need an instance of {@link DocsApiConfiguration}.
 */
@TestPropertySource(properties = {
        "management.server.port=0",
        "springdoc.show-actuator=true",
        "jeap.swagger.status=OPEN"})
class DocsApiSeparateManagementPortIT extends DocsApiTestBase {

    @Autowired
    private ApplicationContext context;
    @Autowired
    private List<GroupedOpenApi> groups;

    @Test
    void withASeparateManagementPort_theApplicationStartsWithTheDocsApi() {
        assertThat(groups).extracting(GroupedOpenApi::getGroup).contains("DeploymentLog-Service-Docs-API");
        // the configuration itself is still created, so the check of system name and issuer still runs
        assertThat(context.getBeansOfType(DocsApiConfiguration.class)).hasSize(1);
    }
}
