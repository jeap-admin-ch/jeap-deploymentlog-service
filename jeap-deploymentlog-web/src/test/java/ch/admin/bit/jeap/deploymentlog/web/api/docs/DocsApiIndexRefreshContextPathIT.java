package ch.admin.bit.jeap.deploymentlog.web.api.docs;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;

import java.time.Duration;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * The background refresh runs outside a request; its links carry the configured context path all the same.
 */
@TestPropertySource(properties = "server.servlet.context-path=/deploymentlog")
class DocsApiIndexRefreshContextPathIT extends DocsApiTestBase {

    @Autowired
    private DocsApiIndexes indexes;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    @AfterEach
    void forgetTheStoredIndexes() {
        jdbcTemplate.update("update docs_index_snapshot set fingerprint = null, entity_tag = null, body = null, "
                            + "computed_at = null");
    }

    @Test
    void theLinksOfTheStoredIndexes_carryTheContextPath() throws Exception {
        String system = uniqueName("System");
        recordDeployment(TestDeployment.of(system, "service", "1.0.0", "DEV",
                ZonedDateTime.of(2028, 3, 6, 10, 0, 0, 0, ZoneOffset.UTC)).withJiraIssueKeys("CTXPATH-1"));
        assertThat(indexes.refresh(Duration.ZERO)).isTrue();

        JsonNode systems = objectMapper.readTree(mockMvc.perform(get("/docs-api/systems")
                .with(authentication(tokenWithDocumentationRead()))).andReturn().getResponse().getContentAsString());
        JsonNode entry = systems.get("systems").valueStream()
                .filter(candidate -> candidate.get("name").asString().equals(system)).findFirst().orElseThrow();
        assertThat(entry.get("currentState").get("contentUrl").asString())
                .isEqualTo("/deploymentlog/docs-api/systems/" + system + "/current-state");

        JsonNode projects = objectMapper.readTree(mockMvc.perform(get("/docs-api/jira-projects")
                .with(authentication(tokenWithDocumentationRead()))).andReturn().getResponse().getContentAsString());
        assertThat(projects.get("projects").valueStream().map(project -> project.get("contentUrl").asString()))
                .contains("/deploymentlog/docs-api/jira-projects/CTXPATH/issues");
    }
}
