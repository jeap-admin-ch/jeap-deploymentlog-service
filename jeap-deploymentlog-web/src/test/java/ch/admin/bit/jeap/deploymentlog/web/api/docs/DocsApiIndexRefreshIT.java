package ch.admin.bit.jeap.deploymentlog.web.api.docs;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Locale;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class DocsApiIndexRefreshIT extends DocsApiTestBase {

    private static final ZonedDateTime T0 = ZonedDateTime.of(2028, 2, 7, 10, 0, 0, 0, ZoneOffset.UTC);
    private static final String[] INDEXES = {"/docs-api/systems", "/docs-api/jira-projects"};

    @Autowired
    private DocsApiIndexes indexes;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    private static String uniqueProject() {
        return "R" + UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase(Locale.ROOT)
                .replaceAll("[0-9]", "X");
    }

    @AfterEach
    void forgetTheStoredIndexes() {
        // The other tests read the indexes computed per request
        jdbcTemplate.update("update docs_index_snapshot set fingerprint = null, entity_tag = null, body = null, "
                            + "computed_at = null");
    }

    @Test
    void theIndexes_areServedAsStored_untilTheNextRefresh() throws Exception {
        recordDeployment(TestDeployment.of(uniqueName("System"), "service", "1.0.0", "DEV", T0)
                .withJiraIssueKeys(uniqueProject() + "-1"));
        assertThat(indexes.refresh(Duration.ZERO)).isTrue();
        String[] stored = {etagOf(INDEXES[0]), etagOf(INDEXES[1])};

        String system = uniqueName("System");
        String project = uniqueProject();
        recordDeployment(TestDeployment.of(system, "service", "1.0.0", "DEV", T0).withJiraIssueKeys(project + "-1"));

        assertThat(etagOf(INDEXES[0])).as("stored").isEqualTo(stored[0]);
        assertThat(etagOf(INDEXES[1])).as("stored").isEqualTo(stored[1]);
        assertThat(body(INDEXES[0])).doesNotContain(system);
        // Answered 304 from the stored tag
        mockMvc.perform(get(INDEXES[0]).with(authentication(tokenWithDocumentationRead()))
                        .header(HttpHeaders.IF_NONE_MATCH, stored[0]))
                .andExpect(status().isNotModified());

        assertThat(indexes.refresh(Duration.ZERO)).isTrue();

        assertThat(etagOf(INDEXES[0])).isNotEqualTo(stored[0]);
        assertThat(body(INDEXES[0])).contains(system);
        assertThat(body(INDEXES[1])).contains(project);
    }

    @Test
    void aStoredIndexTooOld_orOfAnotherInstance_isComputedPerRequest() throws Exception {
        assertThat(indexes.refresh(Duration.ZERO)).isTrue();
        String stale = uniqueName("System");
        recordDeployment(TestDeployment.of(stale, "service", "1.0.0", "DEV", T0));
        assertThat(body(INDEXES[0])).doesNotContain(stale);

        // The refresh stopped long ago
        jdbcTemplate.update("update docs_index_snapshot set computed_at = ?", Timestamp.valueOf("2000-01-01 00:00:00"));
        assertThat(body(INDEXES[0])).contains(stale);

        assertThat(indexes.refresh(Duration.ZERO)).isTrue();
        String other = uniqueName("System");
        recordDeployment(TestDeployment.of(other, "service", "1.0.0", "DEV", T0));
        assertThat(body(INDEXES[0])).doesNotContain(other);

        // An instance with another payload or configuration stored it, e.g. during a rolling upgrade
        jdbcTemplate.update("update docs_index_snapshot set fingerprint = 'another-instance'");
        assertThat(body(INDEXES[0])).contains(other);
    }

    @Test
    void anotherInstanceRefreshing_isNotRepeatedWithinTheLock() {
        assertThat(indexes.refresh(Duration.ofMinutes(1))).isTrue();
        assertThat(indexes.refresh(Duration.ZERO)).as("the lock is held for at least a minute").isFalse();
        jdbcTemplate.update("delete from shedlock where name = ?", DocsApiIndexes.LOCK_NAME);
    }

    private String body(String path) throws Exception {
        return mockMvc.perform(get(path).with(authentication(tokenWithDocumentationRead())))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }
}
