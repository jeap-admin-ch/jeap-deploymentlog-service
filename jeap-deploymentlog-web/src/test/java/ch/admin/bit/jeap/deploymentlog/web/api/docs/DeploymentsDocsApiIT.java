package ch.admin.bit.jeap.deploymentlog.web.api.docs;

import ch.admin.bit.jeap.deploymentlog.domain.DataRetentionRepository;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentRepository;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentState;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class DeploymentsDocsApiIT extends DocsApiTestBase {

    // Each test gets days of its own, far from the days the other tests record on
    private static final AtomicInteger NEXT_DAYS = new AtomicInteger();

    @Autowired
    private DeploymentRepository deploymentRepository;
    @Autowired
    private DataRetentionRepository dataRetentionRepository;
    @Autowired
    private DeploymentDigestProcessor processor;
    @Autowired
    private TransactionTemplate transactionTemplate;

    private static LocalDate uniqueDay() {
        return LocalDate.of(2031, 1, 1).plusDays(3L * NEXT_DAYS.getAndIncrement());
    }

    private static ZonedDateTime noonOf(LocalDate day) {
        // 11:00 UTC is 12:00 in Zurich in winter
        return day.atTime(11, 0).atZone(java.time.ZoneOffset.UTC);
    }

    @Test
    void deployment_isDeliveredInFull_withFullLinksAndItsEntityTag() throws Exception {
        LocalDate day = uniqueDay();
        String system = uniqueName("System");
        TestDeployment deployment = TestDeployment.of(system, "service", "3.1.0", "DEV", noonOf(day))
                .withJiraIssueKeys(" proj-7 ");
        recordDeployment(deployment);

        MvcResult result = mockMvc.perform(get("/docs-api/deployments/" + deployment.externalId())
                        .with(authentication(tokenWithDocumentationRead())))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-cache"))
                .andReturn();
        JsonNode payload = objectMapper.readTree(result.getResponse().getContentAsString());

        assertThat(result.getResponse().getHeader(HttpHeaders.ETAG)).isEqualTo(quoted(payload.get("etag").asString()));
        assertThat(payload.get("etag").asString()).matches("sha256:[0-9a-f]{64}");
        assertThat(payload.get("externalId").asString()).isEqualTo(deployment.externalId());
        assertThat(payload.get("kind").asString()).isEqualTo("DEPLOYMENT");
        assertThat(payload.get("state").asString()).isEqualTo("SUCCESS");
        assertThat(payload.get("startedAt").asString()).isEqualTo(day + "T12:00:00+01:00");
        assertThat(payload.get("endedAt").asString()).isEqualTo(day + "T12:05:00+01:00");
        assertThat(payload.get("system").asString()).isEqualTo(system);
        assertThat(payload.get("component").asString()).isEqualTo("service");
        assertThat(payload.get("environment").asString()).isEqualTo("DEV");
        assertThat(payload.get("deploymentTypes").get(0).asString()).isEqualTo("CODE");
        assertThat(payload.get("finalDeploymentEnvironments").get(0).asString()).isEqualTo("PROD");
        assertThat(payload.get("version").get("name").asString()).isEqualTo("3.1.0");
        assertThat(payload.get("version").get("deploymentUnit").get("type").asString()).isEqualTo("DOCKER_IMAGE");
        assertThat(payload.get("version").get("deploymentUnit").get("coordinates").asString())
                .isEqualTo(coordinatesOf(deployment));
        assertThat(payload.get("target").get("type").asString()).isEqualTo("AWS");
        assertThat(payload.get("remedyChange").get("id").asString()).isEqualTo("CRQ000010381031");
        assertThat(payload.get("remedyChange").get("url").asString()).isEqualTo("https://remedy/CRQ000010381031");
        assertThat(payload.get("links").get(0).get("label").asString()).isEqualTo("Pipeline Run");
        assertThat(payload.get("references").get(0).asString()).isEqualTo(referenceIdentifierOf(deployment));
        assertThat(payload.get("buildJobLinks")).isEmpty();
        assertThat(payload.get("changelog").get("comparedToVersion").asString()).isEqualTo("0.9.0");
        assertThat(payload.get("changelog").get("jiraIssues").get(0).get("key").asString()).isEqualTo("PROJ-7");
        assertThat(payload.get("changelog").get("jiraIssues").get(0).get("url").asString())
                .isEqualTo("https://foo/browse/PROJ-7");
    }

    @Test
    void anUndeployment_isDeliveredAsSuch_andCountsInItsDay() throws Exception {
        LocalDate day = uniqueDay();
        String system = uniqueName("System");
        recordDeployment(TestDeployment.of(system, "service", "1.0.0", "DEV", noonOf(day)));
        String undeploymentId = uniqueName("undeployment");

        putAsWriter("/api/system/" + undeploymentId + "/undeploy", Map.of("systemName", system,
                "componentName", "service", "environmentName", "DEV", "startedBy", "jenkins",
                "startedAt", noonOf(day).plusHours(1).toString()));

        JsonNode undeployment = read("/docs-api/deployments/" + undeploymentId);
        assertThat(undeployment.get("kind").asString()).isEqualTo("UNDEPLOYMENT");
        assertThat(undeployment.get("sequence").asString()).isEqualTo("UNDEPLOYED");
        assertThat(undeployment.get("links")).isEmpty();
        assertThat(read("/docs-api/deployment-days/" + day).get("deployments").get(1).get("externalId").asString())
                .isEqualTo(undeploymentId);
        assertThat(entryOf(day).get("deployments").asInt()).isEqualTo(2);
    }

    @Test
    void day_deliversItsDeploymentsWithTheSamePayloadAndEntityTag_andTheIndexListsItsTag() throws Exception {
        LocalDate day = uniqueDay();
        String system = uniqueName("System");
        TestDeployment first = TestDeployment.of(system, "service", "1.0.0", "DEV", noonOf(day));
        TestDeployment second = TestDeployment.of(system, "service", "1.1.0", "DEV", noonOf(day).plusHours(1));
        recordDeployment(second);
        recordDeployment(first);

        JsonNode index = read("/docs-api/deployment-days?from=" + day);
        JsonNode entry = index.get("days").get(0);
        assertThat(entry.get("day").asString()).isEqualTo(day.toString());
        assertThat(entry.get("deployments").asInt()).isEqualTo(2);
        assertThat(entry.get("contentUrl").asString()).isEqualTo("/docs-api/deployment-days/" + day);

        MvcResult dayResult = mockMvc.perform(get("/docs-api/deployment-days/" + day)
                        .with(authentication(tokenWithDocumentationRead())))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-cache"))
                .andReturn();
        assertThat(dayResult.getResponse().getHeader(HttpHeaders.ETAG)).isEqualTo(quoted(entry.get("etag").asString()));
        JsonNode deployments = objectMapper.readTree(dayResult.getResponse().getContentAsString()).get("deployments");
        assertThat(deployments).hasSize(2);
        assertThat(deployments.get(0).get("externalId").asString()).as("by start").isEqualTo(first.externalId());
        assertThat(deployments.get(1).get("externalId").asString()).isEqualTo(second.externalId());
        String singleDeployment = mockMvc.perform(get("/docs-api/deployments/" + first.externalId())
                        .with(authentication(tokenWithDocumentationRead())))
                .andReturn().getResponse().getContentAsString();
        assertThat(deployments.get(0)).isEqualTo(objectMapper.readTree(singleDeployment));
    }

    @Test
    void dayAndDeployment_areNotModifiedForAMatchingIfNoneMatch() throws Exception {
        LocalDate day = uniqueDay();
        TestDeployment deployment = TestDeployment.of(uniqueName("System"), "service", "1.0.0", "DEV", noonOf(day));
        recordDeployment(deployment);

        for (String path : List.of("/docs-api/deployment-days/" + day, "/docs-api/deployments/" + deployment.externalId(),
                "/docs-api/deployment-days")) {
            String etag = etagOf(path);
            mockMvc.perform(get(path).with(authentication(tokenWithDocumentationRead()))
                            .header(HttpHeaders.IF_NONE_MATCH, etag))
                    .andExpect(status().isNotModified())
                    .andExpect(header().string(HttpHeaders.ETAG, etag))
                    .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-cache"))
                    .andExpect(content().string(""));
        }
    }

    @Test
    void dayIndex_from_limitsTheDays() throws Exception {
        LocalDate earlier = uniqueDay();
        LocalDate later = earlier.plusDays(1);
        String system = uniqueName("System");
        recordDeployment(TestDeployment.of(system, "service", "1.0.0", "DEV", noonOf(earlier)));
        recordDeployment(TestDeployment.of(system, "service", "1.1.0", "DEV", noonOf(later)));

        assertThat(days(read("/docs-api/deployment-days?from=" + earlier))).contains(earlier.toString(), later.toString());
        assertThat(days(read("/docs-api/deployment-days?from=" + later))).contains(later.toString())
                .doesNotContain(earlier.toString());
        assertThat(days(read("/docs-api/deployment-days"))).as("all days without from")
                .contains(earlier.toString(), later.toString());
    }

    @Test
    void theFinalState_changesTheEntityTagOfItsDay() throws Exception {
        LocalDate day = uniqueDay();
        TestDeployment deployment = TestDeployment.of(uniqueName("System"), "service", "1.0.0", "DEV", noonOf(day))
                .withState(DeploymentState.STARTED);
        recordDeployment(deployment);
        String before = etagOf("/docs-api/deployment-days/" + day);

        completeDeployment(deployment.externalId(), DeploymentState.FAILURE, noonOf(day).plusMinutes(3));

        assertDayChanged(day, before);
    }

    @Test
    void aBuildJobLinkPublishedLater_byCoordinates_changesTheDeploymentAndItsDay() throws Exception {
        LocalDate day = uniqueDay();
        // Coordinates and reference identifiers are derived from the component: a component of its own
        TestDeployment deployment = TestDeployment.of(uniqueName("System"), uniqueName("service"), "1.0.0", "DEV",
                noonOf(day));
        recordDeployment(deployment);
        String before = etagOf("/docs-api/deployment-days/" + day);

        putAsWriter("/api/artifact-version/" + UUID.randomUUID(), Map.of("coordinates", coordinatesOf(deployment),
                "buildJobLink", "https://ci.example.com/build/42"));

        assertDayChanged(day, before);
        JsonNode buildJobLink = read("/docs-api/deployments/" + deployment.externalId()).get("buildJobLinks").get(0);
        assertThat(buildJobLink.get("label").asString()).isEqualTo("Build");
        assertThat(buildJobLink.get("url").asString()).isEqualTo("https://ci.example.com/build/42");
    }

    @Test
    void aBuildJobLinkPublishedLater_byReference_changesTheDeploymentAndItsDay() throws Exception {
        LocalDate day = uniqueDay();
        TestDeployment deployment = TestDeployment.of(uniqueName("System"), uniqueName("service"), "1.0.0", "DEV",
                noonOf(day));
        recordDeployment(deployment);
        String before = etagOf("/docs-api/deployment-days/" + day);

        UUID referenceId = UUID.randomUUID();
        putAsWriter("/api/reference/" + referenceId, Map.of("id", referenceId.toString(),
                "type", "BUILD_JOB_LINK_BY_GIT_URL_AND_VERSION",
                "referenceIdentifier", referenceIdentifierOf(deployment),
                "uri", "https://ci.example.com/build/43"));

        assertDayChanged(day, before);
        JsonNode buildJobLink = read("/docs-api/deployments/" + deployment.externalId()).get("buildJobLinks").get(0);
        assertThat(buildJobLink.get("label").asString()).isEqualTo("Build");
        assertThat(buildJobLink.get("url").asString()).isEqualTo("https://ci.example.com/build/43");
    }

    @Test
    void aRename_changesTheDaysOfTheSystemsDeployments() throws Exception {
        LocalDate day = uniqueDay();
        String system = uniqueName("System");
        TestDeployment deployment = TestDeployment.of(system, "service", "1.0.0", "DEV", noonOf(day));
        recordDeployment(deployment);
        String before = etagOf("/docs-api/deployment-days/" + day);

        String renamed = uniqueName("Renamed");
        postAsWriter("/api/system/" + system + "/migrate-to/" + renamed);

        assertDayChanged(day, before);
        assertThat(read("/docs-api/deployments/" + deployment.externalId()).get("system").asString())
                .isEqualTo(renamed);
    }

    @Test
    void aMerge_changesTheDaysOfTheMergedSystemsDeployments() throws Exception {
        LocalDate day = uniqueDay();
        String main = uniqueName("Main");
        String merged = uniqueName("Merged");
        recordDeployment(TestDeployment.of(main, "main-service", "1.0.0", "DEV", noonOf(day).minusDays(1)));
        TestDeployment deployment = TestDeployment.of(merged, "merged-service", "1.0.0", "DEV", noonOf(day));
        recordDeployment(deployment);
        String before = etagOf("/docs-api/deployment-days/" + day);

        postAsWriter("/api/system/" + main + "/merge-from/" + merged);

        assertDayChanged(day, before);
        assertThat(read("/docs-api/deployments/" + deployment.externalId()).get("system").asString())
                .isEqualTo(main);
    }

    @Test
    void dataRetention_removesTheDeploymentFromItsDay() throws Exception {
        LocalDate day = uniqueDay();
        String system = uniqueName("System");
        TestDeployment superseded = TestDeployment.of(system, "service", "1.0.0", "DEV", noonOf(day));
        recordDeployment(superseded);
        recordDeployment(TestDeployment.of(system, "service", "1.1.0", "DEV", noonOf(day).plusHours(1)));
        String before = etagOf("/docs-api/deployment-days/" + day);
        UUID supersededId = deploymentRepository.findByExternalId(superseded.externalId()).orElseThrow().getId();

        transactionTemplate.executeWithoutResult(status ->
                dataRetentionRepository.deleteCandidates(List.of(supersededId), noonOf(day).plusDays(1)));
        awaitDigests();

        assertDayChanged(day, before);
        assertThat(read("/docs-api/deployment-days/" + day).get("deployments")).hasSize(1);
        assertThat(entryOf(day).get("deployments").asInt()).isEqualTo(1);
    }

    @Test
    void theRecomputation_restoresTheStoredTags() throws Exception {
        LocalDate day = uniqueDay();
        recordDeployment(TestDeployment.of(uniqueName("System"), "service", "1.0.0", "DEV", noonOf(day)));
        String stored = etagOf("/docs-api/deployment-days/" + day);
        transactionTemplate.executeWithoutResult(status -> digestRepository.deleteDay(day));
        assertThat(read("/docs-api/deployment-days?from=" + day).get("days").valueStream()
                .map(entry -> entry.get("day").asString())).as("missing from the index").doesNotContain(day.toString());
        // The day itself is read live
        assertThat(etagOf("/docs-api/deployment-days/" + day)).isEqualTo(stored);

        processor.recomputeAll();
        awaitDigests();

        assertThat(etagOf("/docs-api/deployment-days/" + day)).isEqualTo(stored);
        assertThat(quoted(entryOf(day).get("etag").asString())).isEqualTo(stored);
    }

    @Test
    void theRecomputationJob_restoresTheStoredTagsInTheBackground() throws Exception {
        LocalDate day = uniqueDay();
        recordDeployment(TestDeployment.of(uniqueName("System"), "service", "1.0.0", "DEV", noonOf(day)));
        String stored = etagOf("/docs-api/deployment-days/" + day);
        transactionTemplate.executeWithoutResult(status -> digestRepository.deleteDay(day));

        mockMvc.perform(post("/api/jobs/docs-api/digests").header(HttpHeaders.AUTHORIZATION, BASIC_WRITE))
                .andExpect(status().isAccepted());

        awaitDigests();
        assertThat(etagOf("/docs-api/deployment-days/" + day)).isEqualTo(stored);
    }

    @Test
    void unknownDayAndDeployment_areNotFound_anInvalidDayIsABadRequest() throws Exception {
        mockMvc.perform(get("/docs-api/deployment-days/1999-01-01").with(authentication(tokenWithDocumentationRead())))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("No deployment started on 1999-01-01"));
        mockMvc.perform(get("/docs-api/deployments/no-such-deployment")
                        .with(authentication(tokenWithDocumentationRead())))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON));
        mockMvc.perform(get("/docs-api/deployment-days/yesterday").with(authentication(tokenWithDocumentationRead())))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON));
        mockMvc.perform(get("/docs-api/deployment-days?from=2031-13-01")
                        .with(authentication(tokenWithDocumentationRead())))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON));
    }

    private void assertDayChanged(LocalDate day, String etagBefore) throws Exception {
        mockMvc.perform(get("/docs-api/deployment-days/" + day).with(authentication(tokenWithDocumentationRead()))
                        .header(HttpHeaders.IF_NONE_MATCH, etagBefore))
                .andExpect(status().isOk());
        String etagAfter = etagOf("/docs-api/deployment-days/" + day);
        assertThat(etagAfter).isNotEqualTo(etagBefore);
        assertThat(quoted(entryOf(day).get("etag").asString())).as("the index lists the new tag").isEqualTo(etagAfter);
    }

    private JsonNode entryOf(LocalDate day) throws Exception {
        for (JsonNode entry : read("/docs-api/deployment-days?from=" + day).get("days")) {
            if (entry.get("day").asString().equals(day.toString())) {
                return entry;
            }
        }
        throw new AssertionError("Day " + day + " not in the index");
    }

    private static List<String> days(JsonNode index) {
        return index.get("days").valueStream().map(entry -> entry.get("day").asString()).toList();
    }

    private JsonNode read(String path) throws Exception {
        String body = mockMvc.perform(get(path).with(authentication(tokenWithDocumentationRead())))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body);
    }
}
