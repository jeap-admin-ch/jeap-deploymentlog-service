package ch.admin.bit.jeap.deploymentlog.mcp.tools;

import ch.admin.bit.jeap.deploymentlog.domain.DeploymentState;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentTarget;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentType;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentUnit;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentUnitType;
import ch.admin.bit.jeap.deploymentlog.web.DeploymentLogApplication;
import ch.admin.bit.jeap.deploymentlog.web.api.dto.ChangelogDto;
import ch.admin.bit.jeap.deploymentlog.web.api.dto.ComponentVersionCreateDto;
import ch.admin.bit.jeap.deploymentlog.web.api.dto.DeploymentCreateDto;
import ch.admin.bit.jeap.deploymentlog.web.api.dto.DeploymentUpdateStateDto;
import ch.admin.bit.jeap.mcp.config.McpProperties;
import ch.admin.bit.jeap.mcp.test.McpTestClient;
import ch.admin.bit.jeap.mcp.test.McpTestSupportConfiguration;
import ch.admin.bit.jeap.mcp.test.McpTestTokens;
import io.modelcontextprotocol.spec.McpSchema;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.util.TestSocketUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.interceptor.TransactionAttributeSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.lang.reflect.Method;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.ZonedDateTime;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Tests what only the assembled application shows: the published tools and their schemas, the security of the MCP
 * endpoint (token validation, OAuth challenge and metadata, the semantic role), reading real data inside the tool
 * call, the error contract of the starter, and the Basic-auth REST API next to the MCP endpoint. The tool logic itself
 * (lookups, statuses, paging, parameter validation, errors) is covered by unit tests.
 */
@SpringBootTest(classes = DeploymentLogApplication.class, webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT)
@AutoConfigureMockMvc
@Import(McpTestSupportConfiguration.class)
class DeploymentLogMcpToolsIT {

    private static final int PORT = TestSocketUtils.findAvailableTcpPort();
    private static final String BASE_URL = "http://localhost:" + PORT;
    private static final String READ_ROLE = "testsystem_@deployment_#read";
    private static final String BASIC_WRITE = basicAuth("write:secret");
    private static final String BASIC_READ = basicAuth("read:secret");
    private static final Random RANDOM = new Random();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("server.port", () -> PORT);
        registry.add("jeap.security.oauth2.resourceserver.authorization-server.jwk-set-uri",
                () -> BASE_URL + "/mcp-test-jwks/jwks.json");
    }

    @Autowired
    private McpTestTokens tokens;
    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private McpProperties mcpProperties;
    @Autowired
    private TransactionAttributeSource transactionAttributeSource;

    @Test
    void listTools_publishesBothToolsAsReadOnly_withTheirRequiredParameters() {
        try (McpTestClient client = connect()) {
            Map<String, McpSchema.Tool> tools = new HashMap<>();
            client.listTools().forEach(tool -> tools.put(tool.name(), tool));

            assertThat(tools).containsOnlyKeys("get_deployed_version", "get_components", "find_deployments");
            McpSchema.Tool getDeployedVersion = tools.get("get_deployed_version");
            assertThat(schemaProperties(getDeployedVersion)).containsOnlyKeys("componentName", "environment", "systemName");
            assertThat(requiredParameters(getDeployedVersion)).containsExactlyInAnyOrder("componentName", "environment");
            assertThat(getDeployedVersion.annotations().readOnlyHint()).isTrue();
            McpSchema.Tool getComponents = tools.get("get_components");
            assertThat(schemaProperties(getComponents))
                    .containsOnlyKeys("environment", "systemName", "includeUndeployed", "offset", "limit");
            assertThat(requiredParameters(getComponents)).isEmpty();
            assertThat(getComponents.annotations().readOnlyHint()).isTrue();
            McpSchema.Tool findDeployments = tools.get("find_deployments");
            assertThat(schemaProperties(findDeployments)).containsOnlyKeys("systemName", "componentName", "environment",
                    "version", "jiraIssue", "from", "to", "state", "offset", "limit");
            assertThat(requiredParameters(findDeployments)).isEmpty();
            assertThat(((Map<?, ?>) schemaProperties(findDeployments).get("state")).get("enum"))
                    .as("agents see the allowed states").asInstanceOf(InstanceOfAssertFactories.LIST)
                    .containsExactlyInAnyOrder("STARTED", "SUCCESS", "FAILURE", "CANCELLED");
            assertThat(findDeployments.annotations().readOnlyHint()).isTrue();
        }
    }

    @Test
    void getDeployedVersion_readsTheCurrentVersionOfTheComponent() {
        String system = uniqueName("system");
        String current = deploy(system, "service", "DEV", "1.0.0", DeploymentState.SUCCESS);
        deploy(system, "service", "DEV", "1.1.0", DeploymentState.STARTED);

        JsonNode result = callSuccessfully("get_deployed_version",
                Map.of("componentName", "service", "environment", "dev", "systemName", system));

        assertThat(result.get("status").asString()).isEqualTo("DEPLOYED");
        assertThat(result.get("version").asString()).as("a running deployment does not count yet").isEqualTo("1.0.0");
        assertThat(result.get("deploymentId").asString()).isEqualTo(current);
        assertThat(result.get("environment").asString()).isEqualTo("DEV");
        assertThat(result.get("systemName").asString()).isEqualTo(system);
        assertThat(ZonedDateTime.parse(result.get("deployedAt").asString())).isNotNull();
        assertThat(result.get("undeployedAt").isNull()).isTrue();
        assertThat(result.get("source").get("name").asString()).isEqualTo("deploymentlog");
        assertThat(ZonedDateTime.parse(result.get("source").get("retrievedAt").asString())).isNotNull();
    }

    @Test
    void businessErrors_areReturnedWithTheirCode() {
        McpTestClient.ToolResult result = call("get_deployed_version",
                Map.of("componentName", "service", "environment", "DEV", "systemName", "unknown-system"));

        assertThat(result.isError()).isTrue();
        assertThat(result.errorCode()).isEqualTo("SYSTEM_NOT_FOUND");
        assertThat(result.text()).contains("unknown-system");
    }

    @Test
    void getComponents_pagesThroughTheComponentsOfASystem() {
        String system = uniqueName("system");
        deploy(system, "a", "DEV", "1.0.0", DeploymentState.SUCCESS);
        deploy(system, "a", "REF", "0.9.0", DeploymentState.SUCCESS);
        deploy(system, "b", "DEV", "2.0.0", DeploymentState.SUCCESS);

        JsonNode firstPage = callSuccessfully("get_components", Map.of("systemName", system, "limit", 2));
        JsonNode lastPage = callSuccessfully("get_components", Map.of("systemName", system, "limit", 2, "offset", 2));
        JsonNode dev = callSuccessfully("get_components", Map.of("systemName", system, "environment", "dev"));

        assertThat(entries(firstPage)).containsExactly("a/DEV/1.0.0", "a/REF/0.9.0");
        assertThat(firstPage.get("total").asLong()).isEqualTo(3);
        assertThat(firstPage.get("nextOffset").asLong()).isEqualTo(2);
        assertThat(entries(lastPage)).containsExactly("b/DEV/2.0.0");
        assertThat(lastPage.get("nextOffset").isNull()).isTrue();
        assertThat(entries(dev)).containsExactly("a/DEV/1.0.0", "b/DEV/2.0.0");
        assertThat(dev.get("source").get("name").asString()).isEqualTo("deploymentlog");
    }

    @Test
    void findDeployments_returnsTheHistoryOfAComponent_andTheDeploymentsOfAJiraIssue() {
        String system = uniqueName("system");
        String issue = "MCPIT-" + (1 + RANDOM.nextInt(1_000_000));
        String first = deploy(system, "service", "DEV", "1.0.0", DeploymentState.SUCCESS, issue);
        String second = deploy(system, "service", "REF", "1.0.0", DeploymentState.SUCCESS, issue);
        String failed = deploy(system, "service", "DEV", "1.1.0", DeploymentState.FAILURE, "OTHER-1");
        String running = deploy(system, "other", "DEV", "2.0.0", DeploymentState.STARTED, issue);

        JsonNode history = callSuccessfully("find_deployments", Map.of("systemName", system, "componentName", "service", "limit", 2));
        JsonNode byIssue = callSuccessfully("find_deployments", Map.of("jiraIssue", issue.toLowerCase()));
        JsonNode successfulOnDev = callSuccessfully("find_deployments",
                Map.of("systemName", system, "environment", "dev", "state", "SUCCESS"));

        assertThat(ids(history)).as("newest first").containsExactly(failed, second);
        assertThat(history.get("total").asLong()).isEqualTo(3);
        assertThat(history.get("nextOffset").asLong()).isEqualTo(2);
        JsonNode newest = history.get("items").get(0);
        assertThat(newest.get("version").asString()).isEqualTo("1.1.0");
        assertThat(newest.get("environment").asString()).isEqualTo("DEV");
        assertThat(newest.get("state").asString()).isEqualTo("FAILURE");
        assertThat(newest.get("jiraIssueKeys").valueStream().map(JsonNode::asString).toList()).containsExactly("OTHER-1");
        assertThat(newest.get("startedBy").asString()).isEqualTo("user");
        assertThat(ZonedDateTime.parse(newest.get("startedAt").asString())).isNotNull();
        assertThat(ids(byIssue)).containsExactly(running, second, first);
        assertThat(ids(successfulOnDev)).containsExactly(first);
        assertThat(byIssue.get("source").get("name").asString()).isEqualTo("deploymentlog");
    }

    @Test
    void requestWithoutToken_isRejectedWithAnOAuthChallenge() throws Exception {
        HttpResponse<String> response = initialize(null);

        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(response.headers().firstValue("WWW-Authenticate")).hasValueSatisfying(challenge -> assertThat(challenge)
                .contains("resource_metadata=").contains("/.well-known/oauth-protected-resource"));
    }

    @Test
    void invalidTokens_areRejected() throws Exception {
        assertThat(initialize(tokens.expired(READ_ROLE)).statusCode()).isEqualTo(401);
        assertThat(initialize(tokens.forAudience("another-service", READ_ROLE)).statusCode()).isEqualTo(401);
        assertThat(initialize(tokens.fromUnknownIssuer(READ_ROLE)).statusCode()).isEqualTo(401);
        assertThat(initialize(tokens.signedByUnknownKey(READ_ROLE)).statusCode()).isEqualTo(401);
        assertThat(initialize(tokens.withRoles(READ_ROLE)).statusCode()).isEqualTo(200);
    }

    @Test
    void callerWithoutTheSemanticReadRole_isForbidden() {
        for (String roles : List.of("testsystem_@deployment_#write", "othersystem_@deployment_#read", "deploymentlog-read")) {
            try (McpTestClient client = McpTestClient.connect(BASE_URL, "/mcp", tokens.withRoles(roles))) {
                assertThat(client.call("get_deployed_version", Map.of("componentName", "x", "environment", "DEV")).errorCode())
                        .as(roles).isEqualTo("FORBIDDEN");
                assertThat(client.call("get_components", Map.of("environment", "DEV")).errorCode())
                        .as(roles).isEqualTo("FORBIDDEN");
                assertThat(client.call("find_deployments", Map.of("environment", "DEV")).errorCode())
                        .as(roles).isEqualTo("FORBIDDEN");
            }
        }
    }

    @Test
    void protectedResourceMetadata_isPublishedWithoutAuthentication() throws Exception {
        HttpResponse<String> response = HttpClient.newHttpClient().send(HttpRequest.newBuilder()
                .uri(URI.create(BASE_URL + "/.well-known/oauth-protected-resource")).GET().build(), HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode metadata = objectMapper.readTree(response.body());
        assertThat(metadata.get("resource").asString()).isEqualTo("http://localhost/mcp");
        assertThat(metadata.get("authorization_servers").get(0).asString()).isEqualTo("http://localhost/auth");
    }

    @Test
    void restApi_keepsUsingBasicAuth_nextToTheMcpEndpoint() throws Exception {
        String system = uniqueName("system");
        deploy(system, "service", "DEV", "4.2.0", DeploymentState.SUCCESS);

        mockMvc.perform(get("/api/system/{system}/component/service/currentVersion/DEV", system).header("Authorization", BASIC_READ))
                .andExpect(status().isOk())
                .andExpect(content().string("4.2.0"));
        mockMvc.perform(get("/api/system/{system}/component/service/currentVersion/DEV", system)
                        .header("Authorization", "Bearer " + tokens.withRoles(READ_ROLE)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void protectiveDefaults_reachTheStarter_andTheQueryTransactions() throws NoSuchMethodException {
        assertThat(mcpProperties.getLimits().getMaxConcurrentCalls()).isEqualTo(4);
        assertThat(mcpProperties.getTools().get("get_components").getMaxConcurrentCalls()).isEqualTo(2);
        assertThat(mcpProperties.getTools().get("find_deployments").getMaxConcurrentCalls()).isEqualTo(2);
        for (Method query : List.of(
                DeploymentHistoryQueries.class.getMethod("findDeployments", DeploymentFilters.class, long.class, int.class),
                DeploymentLogQueries.class.getMethod("getDeployedVersion", String.class, String.class, String.class),
                DeploymentLogQueries.class.getMethod("getComponents", String.class, String.class, boolean.class, long.class, int.class))) {
            assertThat(transactionAttributeSource.getTransactionAttribute(query, query.getDeclaringClass()).getTimeout())
                    .as("%s: timeout placeholder resolved", query.getName()).isEqualTo(4);
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> schemaProperties(McpSchema.Tool tool) {
        return (Map<String, Object>) tool.inputSchema().get("properties");
    }

    @SuppressWarnings("unchecked")
    private static List<String> requiredParameters(McpSchema.Tool tool) {
        Object required = tool.inputSchema().get("required");
        return required == null ? List.of() : (List<String>) required;
    }

    private McpTestClient connect() {
        return McpTestClient.connect(BASE_URL, "/mcp", tokens.withRoles(READ_ROLE));
    }

    private McpTestClient.ToolResult call(String tool, Map<String, Object> arguments) {
        try (McpTestClient client = connect()) {
            return client.call(tool, arguments);
        }
    }

    private JsonNode callSuccessfully(String tool, Map<String, Object> arguments) {
        McpTestClient.ToolResult result = call(tool, arguments);
        assertThat(result.isError()).as("%s %s failed: %s", tool, arguments, result.text()).isFalse();
        return objectMapper.readTree(result.text());
    }

    private static List<String> entries(JsonNode page) {
        return page.get("items").valueStream()
                .map(item -> item.get("componentName").asString() + "/" + item.get("environment").asString() + "/"
                        + item.get("version").asString())
                .toList();
    }

    private HttpResponse<String> initialize(String token) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder()
                .uri(URI.create(BASE_URL + "/mcp"))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString("""
                        {"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18",\
                        "capabilities":{},"clientInfo":{"name":"it","version":"1.0.0"}}}"""));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static List<String> ids(JsonNode page) {
        return page.get("items").valueStream().map(item -> item.get("deploymentId").asString()).toList();
    }

    private String deploy(String system, String component, String environment, String version, DeploymentState state) {
        return deploy(system, component, environment, version, state, "PROJ-1");
    }

    private String deploy(String system, String component, String environment, String version, DeploymentState state,
                          String jiraIssueKey) {
        String externalId = UUID.randomUUID().toString();
        try {
            mockMvc.perform(put("/api/deployment/{externalId}", externalId)
                            .contentType(MediaType.APPLICATION_JSON)
                            .header("Authorization", BASIC_WRITE)
                            .content(objectMapper.writeValueAsString(deployment(system, component, environment, version, jiraIssueKey))))
                    .andExpect(status().is2xxSuccessful());
            if (state != DeploymentState.STARTED) {
                DeploymentUpdateStateDto stateDto = new DeploymentUpdateStateDto();
                stateDto.setState(state);
                stateDto.setMessage("message");
                stateDto.setProperties(Map.of());
                stateDto.setTimestamp(ZonedDateTime.now());
                mockMvc.perform(put("/api/deployment/{externalId}/state", externalId)
                                .contentType(MediaType.APPLICATION_JSON)
                                .header("Authorization", BASIC_WRITE)
                                .content(objectMapper.writeValueAsString(stateDto)))
                        .andExpect(status().is2xxSuccessful());
            }
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        return externalId;
    }

    private static DeploymentCreateDto deployment(String system, String component, String environment, String version,
                                                  String jiraIssueKey) {
        ComponentVersionCreateDto componentVersion = new ComponentVersionCreateDto();
        componentVersion.setSystemName(system);
        componentVersion.setComponentName(component);
        componentVersion.setVersionName(version);
        componentVersion.setPublishedVersion(false);
        componentVersion.setVersionControlUrl("https://git.example/" + component);
        componentVersion.setCommitRef("abc123");
        componentVersion.setCommittedAt(ZonedDateTime.now());

        ChangelogDto changelog = new ChangelogDto();
        changelog.setComment("comment");
        changelog.setJiraIssueKeys(Set.of(jiraIssueKey));

        DeploymentCreateDto deployment = new DeploymentCreateDto();
        deployment.setEnvironmentName(environment);
        deployment.setTarget(new DeploymentTarget("cf", "http://localhost/cf", "details"));
        deployment.setComponentVersion(componentVersion);
        deployment.setStartedBy("user");
        deployment.setStartedAt(ZonedDateTime.now());
        deployment.setLinks(Set.of());
        deployment.setDeploymentUnit(DeploymentUnit.builder()
                .artifactRepositoryUrl("http://url")
                .coordinates("org:" + component + ":" + version)
                .type(DeploymentUnitType.MAVEN_JAR)
                .build());
        deployment.setDeploymentTypes(Set.of(DeploymentType.CODE));
        deployment.setChangelog(changelog);
        return deployment;
    }

    private static String uniqueName(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8);
    }

    private static String basicAuth(String credentials) {
        return "Basic " + Base64.getEncoder().encodeToString(credentials.getBytes(StandardCharsets.UTF_8));
    }
}
