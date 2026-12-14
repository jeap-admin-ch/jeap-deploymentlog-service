package ch.admin.bit.jeap.deploymentlog.web.api.docs;

import ch.admin.bit.jeap.deploymentlog.domain.System;
import ch.admin.bit.jeap.deploymentlog.domain.SystemRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import tools.jackson.databind.JsonNode;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SystemsDocsApiIT extends DocsApiTestBase {

    private static final ZonedDateTime T0 = ZonedDateTime.of(2026, 10, 20, 10, 0, 0, 0, ZoneId.of("UTC"));
    private static final int CONFLUENCE_COMPONENT_FLOW_MAX_SHOW = 50;

    @Autowired
    private SystemRepository systemRepository;

    @Test
    void currentState_deliversTheDeployedVersionPerEnvironmentWithItsDeploymentAndDrift() throws Exception {
        String system = uniqueName("System");
        TestDeployment prod = TestDeployment.of(system, "service", "1.0.0", "PROD", T0.plusHours(4));
        recordDeployment(TestDeployment.of(system, "service", "1.0.0", "DEV", T0));
        recordDeployment(prod);
        TestDeployment dev = TestDeployment.of(system, "service", "1.1.0", "DEV", T0.plusDays(1));
        recordDeployment(dev);

        JsonNode state = read("/docs-api/systems/" + system + "/current-state");

        assertThat(state.get("system").asString()).isEqualTo(system);
        JsonNode service = state.get("components").get(0);
        assertThat(service.get("name").asString()).isEqualTo("service");
        assertThat(service.get("active").asBoolean()).isTrue();
        JsonNode devState = service.get("environments").get(0);
        assertThat(devState.get("environment").asString()).isEqualTo("DEV");
        assertThat(devState.get("version").asString()).isEqualTo("1.1.0");
        assertThat(devState.get("externalId").asString()).isEqualTo(dev.externalId());
        assertThat(devState.get("deployedAt").asString()).isEqualTo("2026-10-21T12:00:00+02:00");
        assertThat(devState.get("drift").asString()).as("development is not compared").isEqualTo("NONE");
        JsonNode prodState = service.get("environments").get(1);
        assertThat(prodState.get("environment").asString()).isEqualTo("PROD");
        assertThat(prodState.get("version").asString()).isEqualTo("1.0.0");
        assertThat(prodState.get("externalId").asString()).isEqualTo(prod.externalId());
        assertThat(prodState.get("drift").asString()).isEqualTo("CONSISTENT");
    }

    @Test
    void versionFlows_deliverEveryVersionWithLatencyJiraIssuesAndDeployments() throws Exception {
        String system = uniqueName("System");
        TestDeployment dev = TestDeployment.of(system, "service", "1.0.0", "DEV", T0).withJiraIssueKeys(" proj-1 ");
        TestDeployment prod = TestDeployment.of(system, "service", "1.0.0", "PROD", T0.plusHours(4).plusMinutes(12))
                .withJiraIssueKeys("PROJ-1", "PROJ-2");
        recordDeployment(dev);
        recordDeployment(prod);
        recordDeployment(TestDeployment.of(system, "service", "1.1.0", "DEV", T0.plusDays(1)));

        JsonNode service = read("/docs-api/systems/" + system + "/version-flows").get("components").get(0);

        assertThat(service.get("name").asString()).isEqualTo("service");
        JsonNode latest = service.get("versions").get(0);
        assertThat(latest.get("name").asString()).isEqualTo("1.1.0");
        assertThat(latest.get("latency").isNull()).as("not on PROD yet").isTrue();
        JsonNode released = service.get("versions").get(1);
        assertThat(released.get("name").asString()).isEqualTo("1.0.0");
        assertThat(released.get("latency").asString()).isEqualTo("PT4H12M");
        assertThat(released.get("latestDeploymentAt").asString()).isEqualTo("2026-10-20T16:12:00+02:00");
        assertThat(released.get("jiraIssues").get(0).get("key").asString()).isEqualTo("PROJ-1");
        assertThat(released.get("jiraIssues").get(0).get("url").asString()).isEqualTo("https://foo/browse/PROJ-1");
        assertThat(released.get("jiraIssues").get(1).get("key").asString()).isEqualTo("PROJ-2");
        assertThat(released.get("deployments")).hasSize(2);
        JsonNode prodDeployment = released.get("deployments").get(0);
        assertThat(prodDeployment.get("externalId").asString()).isEqualTo(prod.externalId());
        assertThat(prodDeployment.get("environment").asString()).isEqualTo("PROD");
        assertThat(prodDeployment.get("state").asString()).isEqualTo("SUCCESS");
        assertThat(prodDeployment.get("finalDeploymentEnvironments").get(0).asString()).isEqualTo("PROD");
        assertThat(released.get("deployments").get(1).get("externalId").asString()).isEqualTo(dev.externalId());
    }

    @Test
    void versionFlows_haveNoDisplayLimit() throws Exception {
        String system = uniqueName("System");
        int versions = CONFLUENCE_COMPONENT_FLOW_MAX_SHOW + 5;
        for (int version = 1; version <= versions; version++) {
            recordDeployment(TestDeployment.of(system, "service", "1." + version + ".0", "DEV", T0.plusHours(version)));
        }

        JsonNode service = read("/docs-api/systems/" + system + "/version-flows").get("components").get(0);

        assertThat(service.get("versions")).hasSize(versions);
        assertThat(service.get("versions").get(0).get("name").asString()).isEqualTo("1." + versions + ".0");
        assertThat(service.get("versions").get(versions - 1).get("name").asString()).isEqualTo("1.1.0");
    }

    @Test
    void systemIndex_listsTheSystemWithItsComponentsAndTheEntityTagsOfItsResources() throws Exception {
        String system = uniqueName("System");
        recordDeployment(TestDeployment.of(system, "service-b", "1.0.0", "DEV", T0));
        recordDeployment(TestDeployment.of(system, "service-a", "2.0.0", "DEV", T0));

        JsonNode entry = systemIndexEntry(system);

        assertThat(entry.get("group").isNull()).isTrue();
        assertThat(entry.get("aliases")).isEmpty();
        assertThat(entry.get("components").get(0).get("name").asString()).isEqualTo("service-a");
        assertThat(entry.get("components").get(0).get("active").asBoolean()).isTrue();
        assertThat(entry.get("components").get(1).get("name").asString()).isEqualTo("service-b");
        String currentStateUrl = entry.get("currentState").get("contentUrl").asString();
        String versionFlowsUrl = entry.get("versionFlows").get("contentUrl").asString();
        assertThat(currentStateUrl).isEqualTo("/docs-api/systems/" + system + "/current-state");
        assertThat(versionFlowsUrl).isEqualTo("/docs-api/systems/" + system + "/version-flows");
        assertThat(etagOf(currentStateUrl)).isEqualTo(quoted(entry.get("currentState").get("etag").asString()));
        assertThat(etagOf(versionFlowsUrl)).isEqualTo(quoted(entry.get("versionFlows").get("etag").asString()));
    }

    @Test
    void aNewDeployment_changesTheEntityTagsOfItsSystem() throws Exception {
        String system = uniqueName("System");
        recordDeployment(TestDeployment.of(system, "service", "1.0.0", "DEV", T0));
        String currentState = etagOf("/docs-api/systems/" + system + "/current-state");
        String versionFlows = etagOf("/docs-api/systems/" + system + "/version-flows");

        recordDeployment(TestDeployment.of(system, "service", "1.1.0", "DEV", T0.plusHours(1)));

        assertThat(etagOf("/docs-api/systems/" + system + "/current-state")).isNotEqualTo(currentState);
        assertThat(etagOf("/docs-api/systems/" + system + "/version-flows")).isNotEqualTo(versionFlows);
    }

    @Test
    void system_isMatchedIgnoringCase() throws Exception {
        String system = uniqueName("System");
        recordDeployment(TestDeployment.of(system, "service", "1.0.0", "DEV", T0));

        assertThat(read("/docs-api/systems/" + system.toLowerCase() + "/current-state").get("system").asString())
                .isEqualTo(system);
    }

    @Test
    void systemsWhoseNamesDifferOnlyInCase_areEachFoundByTheirOwnName() throws Exception {
        String lower = uniqueName("orders");
        String capitalized = "O" + lower.substring(1);
        recordDeployment(TestDeployment.of(lower, "service", "1.0.0", "DEV", T0));
        // Recording cannot create the second one, it finds the first: such pairs come from older data
        systemRepository.save(new System(capitalized));

        for (String resource : new String[]{"current-state", "version-flows"}) {
            assertThat(read("/docs-api/systems/" + lower + "/" + resource).get("system").asString()).isEqualTo(lower);
            assertThat(read("/docs-api/systems/" + capitalized + "/" + resource).get("system").asString())
                    .isEqualTo(capitalized);
        }
        assertThat(systemIndexEntry(lower)).isNotNull();
        assertThat(systemIndexEntry(capitalized)).isNotNull();
    }

    @Test
    void aSystemNameMatchingSeveralIgnoringCaseAndNoneExactly_isAConflictAsProblemDocument() throws Exception {
        String lower = uniqueName("shipping");
        systemRepository.save(new System(lower));
        systemRepository.save(new System("S" + lower.substring(1)));

        for (String resource : new String[]{"current-state", "version-flows"}) {
            mockMvc.perform(get("/docs-api/systems/" + lower.toUpperCase(Locale.ROOT) + "/" + resource)
                            .with(authentication(tokenWithDocumentationRead())))
                    .andExpect(status().isConflict())
                    .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.status").value(409));
        }
    }

    @Test
    void unknownSystem_isNotFoundAsProblemDocument() throws Exception {
        for (String resource : new String[]{"current-state", "version-flows"}) {
            mockMvc.perform(get("/docs-api/systems/no-such-system/" + resource)
                            .with(authentication(tokenWithDocumentationRead())))
                    .andExpect(status().isNotFound())
                    .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.status").value(404))
                    .andExpect(jsonPath("$.detail").value("No system found with name no-such-system"));
        }
    }

    private JsonNode systemIndexEntry(String system) throws Exception {
        for (JsonNode entry : read("/docs-api/systems").get("systems")) {
            if (entry.get("name").asString().equals(system)) {
                return entry;
            }
        }
        throw new AssertionError("System " + system + " not in the index");
    }

    private JsonNode read(String path) throws Exception {
        String body = mockMvc.perform(get(path).with(authentication(tokenWithDocumentationRead())))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body);
    }
}
