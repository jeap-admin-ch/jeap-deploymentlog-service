package ch.admin.bit.jeap.deploymentlog.web.api.docs;

import ch.admin.bit.jeap.deploymentlog.domain.DeploymentState;
import ch.admin.bit.jeap.security.restclient.JeapOAuth2RestClientBuilderFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.convention.TestBean;
import tools.jackson.databind.JsonNode;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * The webhook call to the Doc Service after a deployment's start, an undeployment and a final state, as an instance
 * runs it: after the recording has committed, with a bearer token of the client registration, naming what changed.
 */
class DocServiceWebhookIT extends DocsApiTestBase {

    private static final DocServiceWebhookStub DOC_SERVICE = DocServiceWebhookStub.start();
    private static final String TOKEN = "Bearer webhook-test-token";

    @DynamicPropertySource
    static void webhook(DynamicPropertyRegistry registry) {
        registry.add("jeap.deploymentlog.doc-service.webhook.enabled", () -> "true");
        registry.add("jeap.deploymentlog.doc-service.webhook.url", DOC_SERVICE::url);
        registry.add("jeap.deploymentlog.doc-service.webhook.client-registration", () -> "doc-service-webhook");
        registry.add("jeap.deploymentlog.doc-service.webhook.timeout", () -> "PT2S");
    }

    @TestBean
    private JeapOAuth2RestClientBuilderFactory restClientBuilderFactory;

    static JeapOAuth2RestClientBuilderFactory restClientBuilderFactory() {
        return DocServiceWebhookStub.restClientBuilderFactory(TOKEN);
    }

    @BeforeEach
    void setUp() {
        DOC_SERVICE.reset();
    }

    @AfterAll
    static void stopDocService() {
        DOC_SERVICE.stop();
    }

    @Test
    void aStartedDeployment_namesTheDeploymentWithItsEntityTagAndDay() throws Exception {
        String system = uniqueName("System");
        ZonedDateTime startedAt = ZonedDateTime.of(2026, 10, 20, 23, 30, 0, 0, ZoneId.of("UTC"));
        TestDeployment deployment = TestDeployment.of(system, "orders-api", "1.0.0", "DEV", startedAt)
                .withState(DeploymentState.STARTED).withJiraIssueKeys("JEAP-1", "JEAP-2");

        recordDeployment(deployment);

        DocServiceWebhookStub.Call call = DOC_SERVICE.nextCall();
        assertThat(call.authorization()).isEqualTo(TOKEN);
        assertThat(call.contentType()).startsWith("application/json");
        JsonNode body = objectMapper.readTree(call.body());
        assertThat(UUID.fromString(body.get("eventId").asString())).isNotNull();
        assertThat(body.get("type").asString()).isEqualTo("deployment-started");
        assertThat(body.get("occurredAt").asString()).isNotBlank();
        assertThat(body.get("deployment").get("externalId").asString()).isEqualTo(deployment.externalId());
        // The tag the docs API answers with for the deployment, unquoted as in its bodies
        assertThat(quoted(body.get("deployment").get("etag").asString()))
                .isEqualTo(etagOf("/docs-api/deployments/" + deployment.externalId()));
        // The day of the docs API, in Swiss time: 23:30 UTC on 20 October is the 21st
        assertThat(body.get("deployment").get("day").asString()).isEqualTo(LocalDate.of(2026, 10, 21).toString());
        assertThat(body.get("system").asString()).isEqualTo(system);
        assertThat(body.get("component").asString()).isEqualTo("orders-api");
        assertThat(body.get("environment").asString()).isEqualTo("DEV");
        assertThat(objectMapper.treeToValue(body.get("jiraIssueKeys"), String[].class))
                .containsExactlyInAnyOrder("JEAP-1", "JEAP-2");
        assertThat(body.get("currentStateChanged").asBoolean()).isFalse();
    }

    @Test
    void aSuccessfulDeployment_changesTheCurrentState() throws Exception {
        TestDeployment deployment = TestDeployment.of(uniqueName("System"), "service", "1.0.0", "DEV",
                ZonedDateTime.now().minusMinutes(10));

        recordDeployment(deployment);

        assertThat(objectMapper.readTree(DOC_SERVICE.nextCall().body()).get("type").asString())
                .isEqualTo("deployment-started");
        JsonNode finished = objectMapper.readTree(DOC_SERVICE.nextCall().body());
        assertThat(finished.get("type").asString()).isEqualTo("deployment-finished");
        assertThat(finished.get("currentStateChanged").asBoolean()).isTrue();
        assertThat(quoted(finished.get("deployment").get("etag").asString()))
                .isEqualTo(etagOf("/docs-api/deployments/" + deployment.externalId()));
    }

    @Test
    void aFailedDeployment_leavesTheCurrentState() throws Exception {
        recordDeployment(TestDeployment.of(uniqueName("System"), "service", "1.0.0", "DEV",
                ZonedDateTime.now().minusMinutes(10)).withState(DeploymentState.FAILURE));

        DOC_SERVICE.nextCall();
        JsonNode finished = objectMapper.readTree(DOC_SERVICE.nextCall().body());
        assertThat(finished.get("type").asString()).isEqualTo("deployment-finished");
        assertThat(finished.get("currentStateChanged").asBoolean()).isFalse();
    }

    @Test
    void anUndeployment_changesTheCurrentStateAtOnce() throws Exception {
        String system = uniqueName("System");
        ZonedDateTime startedAt = ZonedDateTime.now().minusHours(1);
        recordDeployment(TestDeployment.of(system, "service", "1.0.0", "DEV", startedAt));
        DOC_SERVICE.nextCall();
        DOC_SERVICE.nextCall();
        String undeploymentId = uniqueName("undeployment");

        putAsWriter("/api/system/" + undeploymentId + "/undeploy", Map.of("systemName", system,
                "componentName", "service", "environmentName", "DEV", "startedBy", "jenkins",
                "startedAt", startedAt.plusMinutes(30).toString()));

        JsonNode undeployment = objectMapper.readTree(DOC_SERVICE.nextCall().body());
        assertThat(undeployment.get("type").asString()).isEqualTo("undeployment-started");
        assertThat(undeployment.get("deployment").get("externalId").asString()).isEqualTo(undeploymentId);
        assertThat(undeployment.get("currentStateChanged").asBoolean()).isTrue();
        assertThat(undeployment.get("jiraIssueKeys")).isEmpty();
    }

    @Test
    void anUnavailableDocService_doesNotFailTheRecording() throws Exception {
        DOC_SERVICE.answerWith(503);
        TestDeployment deployment = TestDeployment.of(uniqueName("System"), "service", "1.0.0", "DEV",
                ZonedDateTime.now().minusMinutes(10));

        // Fails the test unless both the start and the final state are answered with 2xx
        recordDeployment(deployment);

        DOC_SERVICE.nextCall();
        DOC_SERVICE.nextCall();
        assertThat(read("/docs-api/deployments/" + deployment.externalId()).get("state").asString())
                .isEqualTo("SUCCESS");
    }

    @Test
    void aRepeatedRecording_callsNoWebhook() throws Exception {
        TestDeployment deployment = TestDeployment.of(uniqueName("System"), "service", "1.0.0", "DEV",
                ZonedDateTime.now().minusMinutes(10)).withState(DeploymentState.STARTED);
        recordDeployment(deployment);
        DOC_SERVICE.nextCall();

        // The pipeline retries the PUT: the deployment exists already, nothing was recorded
        recordDeployment(deployment);

        assertThat(DOC_SERVICE.callsWithin(Duration.ofMillis(500))).isEmpty();
    }

    @Test
    void aRepeatedFinalState_callsNoWebhook() throws Exception {
        TestDeployment deployment = TestDeployment.of(uniqueName("System"), "service", "1.0.0", "DEV",
                ZonedDateTime.now().minusMinutes(10));
        recordDeployment(deployment);
        DOC_SERVICE.nextCall();
        assertThat(objectMapper.readTree(DOC_SERVICE.nextCall().body()).get("type").asString())
                .isEqualTo("deployment-finished");

        // The pipeline retries the PUT of the final state
        completeDeployment(deployment.externalId(), DeploymentState.SUCCESS, ZonedDateTime.now());

        assertThat(DOC_SERVICE.callsWithin(Duration.ofMillis(500))).isEmpty();
    }

    private JsonNode read(String path) throws Exception {
        return objectMapper.readTree(mockMvc.perform(get(path).with(authentication(tokenWithDocumentationRead())))
                .andReturn().getResponse().getContentAsString());
    }
}
