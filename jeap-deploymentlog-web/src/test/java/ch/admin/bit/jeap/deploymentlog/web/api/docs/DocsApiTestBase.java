package ch.admin.bit.jeap.deploymentlog.web.api.docs;

import ch.admin.bit.jeap.deploymentlog.domain.DeploymentDigestRepository;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentState;
import ch.admin.bit.jeap.security.resource.semanticAuthentication.SemanticApplicationRole;
import ch.admin.bit.jeap.security.resource.token.JeapAuthenticationToken;
import ch.admin.bit.jeap.security.test.resource.JeapAuthenticationTestTokenBuilder;
import org.awaitility.Awaitility;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The application as an instance runs it, with the resource server chain of the jEAP security starter. The system
 * name of the semantic roles is the one configured in the test {@code application.yml}.
 */
@SpringBootTest
@AutoConfigureMockMvc
abstract class DocsApiTestBase {

    private static final String SYSTEM_NAME = "jme";

    protected static final String BASIC_WRITE = "Basic " + Base64.getEncoder().encodeToString("write:secret".getBytes());

    @Autowired
    protected MockMvc mockMvc;
    @Autowired
    protected ObjectMapper objectMapper;
    @Autowired
    protected DeploymentDigestRepository digestRepository;
    @Autowired
    private JdbcTemplate jdbcTemplateForQueue;

    /**
     * @return the entries of the digest queue that failed in fewer than {@code maxAttempts} runs
     */
    protected int queuedDigests(int maxAttempts) {
        return jdbcTemplateForQueue.queryForObject("select count(*) from docs_digest_pending where attempts < ?",
                Integer.class, maxAttempts);
    }

    /**
     * Waits until the digests of every write so far are stored: they are processed after the commit, on a thread of
     * their own. The processor deletes its queue entries in the transaction that stores their digests.
     */
    protected void awaitDigests() {
        Awaitility.await().atMost(Duration.ofSeconds(30)).pollInterval(Duration.ofMillis(20))
                .until(() -> queuedDigests(Integer.MAX_VALUE) == 0);
    }

    protected static String uniqueName(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8);
    }

    /**
     * Records a code deployment through {@code /api/**}, the way the build pipelines do, and completes it.
     */
    protected void recordDeployment(TestDeployment deployment) throws Exception {
        recordDeploymentWithoutAwaiting(deployment);
        awaitDigests();
    }

    /**
     * Like {@link #recordDeployment}, without waiting for the digests of the initial recording.
     */
    protected void recordDeploymentWithoutAwaiting(TestDeployment deployment) throws Exception {
        Map<String, Object> componentVersion = new HashMap<>();
        componentVersion.put("systemName", deployment.system());
        componentVersion.put("componentName", deployment.component());
        componentVersion.put("versionName", deployment.version());
        componentVersion.put("publishedVersion", false);
        componentVersion.put("versionControlUrl", "https://git.example.com/" + deployment.component() + "/commit/abc");
        componentVersion.put("commitRef", "abc");
        componentVersion.put("committedAt", deployment.startedAt().minusHours(1).toString());

        Map<String, Object> body = new HashMap<>();
        body.put("startedAt", deployment.startedAt().toString());
        body.put("startedBy", "deploy-bot");
        body.put("environmentName", deployment.environment());
        body.put("target", Map.of("type", "AWS", "url", "https://aws.example.com", "details", "cluster: x"));
        body.put("links", Set.of(Map.of("label", "Pipeline Run", "url", "https://ci.example.com/run/1")));
        body.put("componentVersion", componentVersion);
        body.put("finalDeploymentEnvironments", List.of("PROD"));
        body.put("deploymentUnit", Map.of("type", "DOCKER_IMAGE",
                "coordinates", "registry.example.com/" + deployment.component() + ":" + deployment.version(),
                "artifactRepositoryUrl", "https://registry.example.com"));
        body.put("changelog", Map.of("comparedToVersion", "0.9.0", "jiraIssueKeys", deployment.jiraIssueKeys()));
        body.put("remedyChangeId", "CRQ000010381031");
        body.put("deploymentTypes", Set.of("CODE"));
        body.put("referenceIdentifiers", Set.of(referenceIdentifierOf(deployment)));

        mockMvc.perform(put("/api/deployment/{externalId}", deployment.externalId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .header(HttpHeaders.AUTHORIZATION, BASIC_WRITE)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().is2xxSuccessful());
        if (deployment.state() != DeploymentState.STARTED) {
            completeDeployment(deployment.externalId(), deployment.state(), deployment.startedAt().plusMinutes(5));
        }
    }

    protected static String referenceIdentifierOf(TestDeployment deployment) {
        return "https://git.example.com/" + deployment.component() + "@" + deployment.version();
    }

    protected static String coordinatesOf(TestDeployment deployment) {
        return "registry.example.com/" + deployment.component() + ":" + deployment.version();
    }

    protected void putAsWriter(String path, Object body) throws Exception {
        mockMvc.perform(put(path)
                        .contentType(MediaType.APPLICATION_JSON)
                        .header(HttpHeaders.AUTHORIZATION, BASIC_WRITE)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().is2xxSuccessful());
        awaitDigests();
    }

    protected void postAsWriter(String path) throws Exception {
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path)
                        .header(HttpHeaders.AUTHORIZATION, BASIC_WRITE))
                .andExpect(status().is2xxSuccessful());
        awaitDigests();
    }

    protected void completeDeployment(String externalId, DeploymentState state, ZonedDateTime at) throws Exception {
        mockMvc.perform(put("/api/deployment/{externalId}/state", externalId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .header(HttpHeaders.AUTHORIZATION, BASIC_WRITE)
                        .content(objectMapper.writeValueAsString(Map.of("state", state.name(),
                                "timestamp", at.toString()))))
                .andExpect(status().is2xxSuccessful());
        awaitDigests();
    }

    protected record TestDeployment(String externalId, String system, String component, String version,
                                    String environment, ZonedDateTime startedAt, DeploymentState state,
                                    Set<String> jiraIssueKeys) {

        static TestDeployment of(String system, String component, String version, String environment,
                                 ZonedDateTime startedAt) {
            return new TestDeployment(uniqueName(component + "-" + environment), system, component, version,
                    environment, startedAt, DeploymentState.SUCCESS, Set.of());
        }

        TestDeployment withState(DeploymentState newState) {
            return new TestDeployment(externalId, system, component, version, environment, startedAt, newState,
                    jiraIssueKeys);
        }

        TestDeployment withJiraIssueKeys(String... keys) {
            return new TestDeployment(externalId, system, component, version, environment, startedAt, state,
                    Set.of(keys));
        }
    }

    protected static JeapAuthenticationToken tokenWithDocumentationRead() {
        return tokenWithRole(role(SYSTEM_NAME, "deployment-documentation", "read"));
    }

    protected static JeapAuthenticationToken tokenWithDocumentationWrite() {
        return tokenWithRole(role(SYSTEM_NAME, "deployment-documentation", "write"));
    }

    protected static JeapAuthenticationToken tokenOfAnotherSystem() {
        return tokenWithRole(role("another-system", "deployment-documentation", "read"));
    }

    protected static JeapAuthenticationToken tokenWithoutRoles() {
        return JeapAuthenticationTestTokenBuilder.create().build();
    }

    /**
     * The {@code ETag} header value of a tag listed in a body: the bodies hold the tag unquoted.
     */
    protected static String quoted(String tag) {
        return "\"" + tag + "\"";
    }

    protected String etagOf(String path) throws Exception {
        return mockMvc.perform(get(path).with(authentication(tokenWithDocumentationRead())))
                .andExpect(status().isOk())
                .andReturn().getResponse().getHeader(HttpHeaders.ETAG);
    }

    private static JeapAuthenticationToken tokenWithRole(SemanticApplicationRole role) {
        return JeapAuthenticationTestTokenBuilder.create().withUserRoles(role).build();
    }

    private static SemanticApplicationRole role(String system, String resource, String operation) {
        return SemanticApplicationRole.builder()
                .system(system)
                .resource(resource)
                .operation(operation)
                .build();
    }
}
