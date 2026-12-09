package ch.admin.bit.jeap.deploymentlog.web.api.docs;

import ch.admin.bit.jeap.deploymentlog.domain.DeploymentState;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import tools.jackson.databind.JsonNode;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Locale;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class JiraProjectsDocsApiIT extends DocsApiTestBase {

    // Years ago: no activity period applies
    private static final ZonedDateTime T0 = ZonedDateTime.of(2019, 3, 4, 10, 0, 0, 0, ZoneId.of("UTC"));

    private static String uniqueProject() {
        return "J" + UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase(Locale.ROOT);
    }

    @Test
    void issues_deliverHowFarTheCodeGot_theLatestDeploymentAndEveryDeployment() throws Exception {
        String project = uniqueProject();
        String system = uniqueName("System");
        TestDeployment dev = TestDeployment.of(system, "service", "1.0.0", "DEV", T0)
                .withJiraIssueKeys(project.toLowerCase(Locale.ROOT) + "-10", project + "-9");
        TestDeployment prod = TestDeployment.of(system, "service", "1.0.0", "PROD", T0.plusDays(1))
                .withJiraIssueKeys(project + "-10")
                .withState(DeploymentState.FAILURE);
        TestDeployment started = TestDeployment.of(system, "other", "2.0.0", "DEV", T0.plusDays(2))
                .withJiraIssueKeys(project + "-11")
                .withState(DeploymentState.STARTED);
        recordDeployment(prod);
        recordDeployment(dev);
        recordDeployment(started);

        JsonNode issues = read("/docs-api/jira-projects/" + project.toLowerCase(Locale.ROOT) + "/issues");

        assertThat(issues.get("project").asString()).isEqualTo(project);
        assertThat(issues.get("issues")).hasSize(3);
        assertThat(issues.get("issues").get(0).get("key").asString()).as("by issue number").isEqualTo(project + "-9");
        JsonNode issue10 = issues.get("issues").get(1);
        assertThat(issue10.get("key").asString()).isEqualTo(project + "-10");
        assertThat(issue10.get("url").asString()).isEqualTo("https://foo/browse/" + project + "-10");
        assertThat(issue10.get("status").get("reached").asString()).isEqualTo("DEV");
        assertThat(issue10.get("status").get("failedHigher").asString()).isEqualTo("PROD");
        assertThat(issue10.get("latestDeployment").get("externalId").asString()).isEqualTo(prod.externalId());
        assertThat(issue10.get("latestDeployment").get("startedAt").asString()).isEqualTo("2019-03-05T11:00:00+01:00");
        assertThat(issue10.get("deployments")).hasSize(2);
        assertThat(issue10.get("deployments").get(0).asString()).as("oldest first").isEqualTo(dev.externalId());
        assertThat(issue10.get("deployments").get(1).asString()).isEqualTo(prod.externalId());
        JsonNode issue11 = issues.get("issues").get(2);
        assertThat(issue11.get("status").get("reached").isNull()).as("still running").isTrue();
        assertThat(issue11.get("status").get("failedHigher").isNull()).isTrue();
    }

    @Test
    void index_listsTheProjectWithTheEntityTagOfItsIssues_whichChangesWithANewDeployment() throws Exception {
        String project = uniqueProject();
        String system = uniqueName("System");
        recordDeployment(TestDeployment.of(system, "service", "1.0.0", "DEV", T0).withJiraIssueKeys(project + "-1"));

        JsonNode entry = indexEntry(project);
        String contentUrl = entry.get("contentUrl").asString();
        assertThat(contentUrl).isEqualTo("/docs-api/jira-projects/" + project + "/issues");
        assertThat(entry.get("issues").asInt()).isEqualTo(1);
        assertThat(etagOf(contentUrl)).isEqualTo(quoted(entry.get("etag").asString()));

        recordDeployment(TestDeployment.of(system, "service", "1.0.0", "PROD", T0.plusHours(2))
                .withJiraIssueKeys(project + "-1", project + "-2"));

        JsonNode changed = indexEntry(project);
        assertThat(changed.get("etag").asString()).isNotEqualTo(entry.get("etag").asString());
        assertThat(quoted(changed.get("etag").asString())).isEqualTo(etagOf(contentUrl));
        assertThat(changed.get("issues").asInt()).isEqualTo(2);
    }

    /**
     * The index is computed one project at a time (see {@link DocsApiIndexComputation#buildJiraProjectIndex}), not
     * from one combined load of every project's deployments: two distinct, unrelated projects must both still be
     * listed, each with its own issue count and the entity tag of its own issues resource.
     */
    @Test
    void index_listsEveryDistinctProject_computedOnItsOwn() throws Exception {
        String firstProject = uniqueProject();
        String secondProject = uniqueProject();
        String system = uniqueName("System");
        recordDeployment(TestDeployment.of(system, "service", "1.0.0", "DEV", T0)
                .withJiraIssueKeys(firstProject + "-1"));
        recordDeployment(TestDeployment.of(system, "other", "1.0.0", "DEV", T0.plusHours(1))
                .withJiraIssueKeys(secondProject + "-1", secondProject + "-2"));

        JsonNode firstEntry = indexEntry(firstProject);
        JsonNode secondEntry = indexEntry(secondProject);

        assertThat(firstEntry.get("issues").asInt()).isEqualTo(1);
        assertThat(secondEntry.get("issues").asInt()).isEqualTo(2);
        assertThat(etagOf(firstEntry.get("contentUrl").asString())).isEqualTo(quoted(firstEntry.get("etag").asString()));
        assertThat(etagOf(secondEntry.get("contentUrl").asString())).isEqualTo(quoted(secondEntry.get("etag").asString()));
    }

    @Test
    void aProjectWhoseKeyIsAPrefixOfAnother_onlyDeliversItsOwnIssues() throws Exception {
        String project = uniqueProject();
        String system = uniqueName("System");
        recordDeployment(TestDeployment.of(system, "service", "1.0.0", "DEV", T0)
                .withJiraIssueKeys(project + "-1", project + "X-2"));

        JsonNode issues = read("/docs-api/jira-projects/" + project + "/issues").get("issues");

        assertThat(issues).hasSize(1);
        assertThat(issues.get(0).get("key").asString()).isEqualTo(project + "-1");
    }

    @Test
    void issueNumbersBeyondALong_areOrderedByNumber() throws Exception {
        String project = uniqueProject();
        recordDeployment(TestDeployment.of(uniqueName("System"), "service", "1.0.0", "DEV", T0)
                .withJiraIssueKeys(project + "-99999999999999999999", project + "-10", project + "-9"));

        JsonNode issues = read("/docs-api/jira-projects/" + project + "/issues").get("issues");

        assertThat(issues.valueStream().map(issue -> issue.get("key").asString()))
                .containsExactly(project + "-9", project + "-10", project + "-99999999999999999999");
        assertThat(indexEntry(project).get("issues").asInt()).isEqualTo(3);
    }

    @Test
    void anUnderscoreInTheProjectKey_isNoWildcard() throws Exception {
        String project = uniqueProject();
        String withUnderscore = project.substring(0, 3) + "_" + project.substring(4);
        recordDeployment(TestDeployment.of(uniqueName("System"), "service", "1.0.0", "DEV", T0)
                .withJiraIssueKeys(withUnderscore + "-1", project + "-2"));

        JsonNode issues = read("/docs-api/jira-projects/" + withUnderscore + "/issues").get("issues");

        assertThat(issues.valueStream().map(issue -> issue.get("key").asString())).containsExactly(withUnderscore + "-1");
    }

    @Test
    void whatCannotBeAProjectKey_isNotFound() throws Exception {
        recordDeployment(TestDeployment.of(uniqueName("System"), "service", "1.0.0", "DEV", T0)
                .withJiraIssueKeys(uniqueProject() + "-1"));

        // An encoded '%' is rejected by the security firewall already
        mockMvc.perform(get("/docs-api/jira-projects/%25/issues").with(authentication(tokenWithDocumentationRead())))
                .andExpect(status().isBadRequest());
        // Not a pattern either: no project key, so not found without a query
        for (String key : new String[]{"1ABC", "A-B", "AB*"}) {
            mockMvc.perform(get("/docs-api/jira-projects/" + key + "/issues")
                            .with(authentication(tokenWithDocumentationRead())))
                    .andExpect(status().isNotFound())
                    .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON));
        }
    }

    @Test
    void unknownProject_isNotFoundAsProblemDocument() throws Exception {
        mockMvc.perform(get("/docs-api/jira-projects/NOSUCHPROJECT/issues")
                        .with(authentication(tokenWithDocumentationRead())))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("No deployment names an issue of the Jira project NOSUCHPROJECT"));
    }

    private JsonNode indexEntry(String project) throws Exception {
        for (JsonNode entry : read("/docs-api/jira-projects").get("projects")) {
            if (entry.get("key").asString().equals(project)) {
                return entry;
            }
        }
        throw new AssertionError("Project " + project + " not in the index");
    }

    private JsonNode read(String path) throws Exception {
        String body = mockMvc.perform(get(path).with(authentication(tokenWithDocumentationRead())))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body);
    }
}
