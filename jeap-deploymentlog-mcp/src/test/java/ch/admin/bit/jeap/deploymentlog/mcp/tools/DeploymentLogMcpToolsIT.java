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
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.spec.McpSchema;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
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
import java.time.Duration;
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
 * Tests what only the assembled application shows: the published tools and their schemas, the open MCP endpoint
 * (anonymous calls) of an instance that is an OAuth2 resource server for its docs API, reading real data inside the
 * tool call, the error contract of the starter, and the Basic-auth REST API next to the MCP endpoint. The tool logic
 * itself (lookups, statuses, paging, parameter validation, errors) is covered by unit tests.
 */
@SpringBootTest(classes = DeploymentLogApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
class DeploymentLogMcpToolsIT {

    private static final String BASIC_WRITE = basicAuth("write:secret");
    private static final String BASIC_READ = basicAuth("read:secret");
    private static final Random RANDOM = new Random();
    private static final String INITIALIZE_REQUEST = """
            {"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18",\
            "capabilities":{},"clientInfo":{"name":"it","version":"1.0.0"}}}""";

    @LocalServerPort
    private int port;
    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private McpProperties mcpProperties;
    @Autowired
    private TransactionAttributeSource transactionAttributeSource;

    @Test
    void listTools_publishesTheToolsAsReadOnly_withTheirRequiredParameters() {
        try (McpSyncClient client = connectAnonymously()) {
            Map<String, McpSchema.Tool> tools = new HashMap<>();
            client.listTools().tools().forEach(tool -> tools.put(tool.name(), tool));

            assertThat(tools).containsOnlyKeys("get_systems", "get_deployed_version", "get_components", "find_deployments");
            McpSchema.Tool getSystems = tools.get("get_systems");
            assertThat(schemaProperties(getSystems)).isNullOrEmpty();
            assertThat(getSystems.annotations().readOnlyHint()).isTrue();
            McpSchema.Tool getDeployedVersion = tools.get("get_deployed_version");
            assertThat(schemaProperties(getDeployedVersion)).containsOnlyKeys("componentName", "environment", "systemName");
            assertThat(requiredParameters(getDeployedVersion)).containsExactlyInAnyOrder("componentName", "environment");
            assertThat(getDeployedVersion.annotations().readOnlyHint()).isTrue();
            McpSchema.Tool getComponents = tools.get("get_components");
            assertThat(schemaProperties(getComponents))
                    .containsOnlyKeys("systemName", "environment", "includeUndeployed", "offset", "limit");
            assertThat(requiredParameters(getComponents)).containsExactly("systemName");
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
        deploy(system, "service", "DEV", "1.0.0", DeploymentState.SUCCESS);
        deploy(system, "service", "DEV", "1.1.0", DeploymentState.STARTED);

        McpTestClient.ToolResult raw = call("get_deployed_version",
                Map.of("componentName", "service", "environment", "dev", "systemName", system));
        JsonNode result = successful(raw);

        assertThat(result.get("status").asString()).isEqualTo("DEPLOYED");
        assertThat(result.get("version").asString()).as("a running deployment does not count yet").isEqualTo("1.0.0");
        assertThat(result.has("deploymentId")).as("find_deployments finds the deployment").isFalse();
        assertThat(result.get("environment").asString()).isEqualTo("DEV");
        assertThat(result.get("systemName").asString()).isEqualTo(system);
        assertThat(ZonedDateTime.parse(result.get("deployedAt").asString())).isNotNull();
        assertThat(result.has("undeployedAt")).as("fields without a value are left out").isFalse();
        assertThat(raw.text()).doesNotContain("null");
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
        assertThat(lastPage.has("nextOffset")).isFalse();
        assertThat(entries(dev)).containsExactly("a/DEV/1.0.0", "b/DEV/2.0.0");
        assertThat(firstPage.get("filters").get("systemName").asString()).isEqualTo(system);
        assertThat(firstPage.get("filters").has("environment")).isFalse();
        assertThat(dev.get("filters").get("environment").asString()).as("the stored name").isEqualTo("DEV");
        assertThat(firstPage.get("items").get(0).has("systemName")).as("given once in the filters").isFalse();
        assertThat(dev.get("items").get(0).has("environment")).as("given once in the filters").isFalse();
        assertThat(dev.get("source").get("name").asString()).isEqualTo("deploymentlog");
    }

    @Test
    void getComponents_withoutSystemName_isRejected() {
        McpTestClient.ToolResult missing = call("get_components", Map.of("environment", "DEV"));
        McpTestClient.ToolResult blank = call("get_components", Map.of("systemName", " ", "environment", "DEV"));

        assertThat(missing.isError()).isTrue();
        assertThat(missing.text()).as("rejected by the input schema validation of the MCP SDK, before the tool runs")
                .contains("systemName");
        assertThat(blank.isError()).isTrue();
        assertThat(blank.errorCode()).as("error text: %s", blank.text()).isEqualTo("INVALID_PARAMETER");
        assertThat(blank.text()).contains("'systemName' is required");
    }

    @Test
    void getSystems_listsTheSystems_withTheirDeployedComponentsPerEnvironment() {
        String system = uniqueName("system");
        deploy(system, "a", "DEV", "1.0.0", DeploymentState.SUCCESS);
        deploy(system, "b", "DEV", "1.0.0", DeploymentState.SUCCESS);
        deploy(system, "a", "REF", "1.0.0", DeploymentState.SUCCESS);
        deploy(system, "c", "REF", "1.0.0", DeploymentState.STARTED);
        String notYetDeployed = uniqueName("system");
        deploy(notYetDeployed, "a", "DEV", "1.0.0", DeploymentState.STARTED);

        McpTestClient.ToolResult raw = call("get_systems", Map.of());
        JsonNode result = successful(raw);

        JsonNode entry = systemEntry(result, system);
        assertThat(entry.get("deployedComponents").get("DEV").asLong()).isEqualTo(2);
        assertThat(entry.get("deployedComponents").get("REF").asLong()).as("a running deployment does not count yet").isEqualTo(1);
        assertThat(entry.has("aliases")).as("no aliases, left out").isFalse();
        assertThat(systemEntry(result, notYetDeployed).has("deployedComponents")).isFalse();
        assertThat(result.get("total").asInt()).isEqualTo(result.get("items").size());
        assertThat(result.get("source").get("name").asString()).isEqualTo("deploymentlog");
        assertThat(raw.text()).doesNotContain("null");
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
        assertThat(newest.has("systemName") || newest.has("componentName")).as("given once in the filters").isFalse();
        assertThat(history.get("filters").get("componentName").asString()).isEqualTo("service");
        assertThat(byIssue.get("filters").get("jiraIssue").asString()).as("normalized").isEqualTo(issue);
        assertThat(byIssue.get("items").get(0).get("systemName").asString()).isEqualTo(system);
        assertThat(successfulOnDev.get("filters").get("environment").asString()).isEqualTo("DEV");
        assertThat(successfulOnDev.get("items").get(0).has("state")).isFalse();
    }

    @Test
    void mcpEndpoint_isOpen_withoutAnyCredentials() throws Exception {
        HttpResponse<String> response = initializeAnonymously();

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("WWW-Authenticate")).as("no OAuth challenge").isEmpty();
        assertThat(response.body()).contains("\"name\":\"deploymentlog\"");
    }

    @Test
    void oAuthProtectedResourceMetadata_namesTheEndpointAndTheIssuer() throws Exception {
        HttpResponse<String> response = HttpClient.newHttpClient().send(HttpRequest.newBuilder()
                .uri(URI.create(baseUrl() + "/.well-known/oauth-protected-resource")).GET().build(), HttpResponse.BodyHandlers.ofString());

        // Published because every instance is an OAuth2 resource server (for the docs API); calls stay anonymous
        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode metadata = objectMapper.readTree(response.body());
        assertThat(metadata.get("resource").asString()).isEqualTo("https://deploymentlog.example.com/mcp");
        assertThat(metadata.get("authorization_servers").get(0).asString()).isEqualTo("http://localhost:8180/auth");
    }

    @Test
    void mcpEndpoint_rejectsAnInvalidToken() throws Exception {
        HttpResponse<String> response = HttpClient.newHttpClient().send(HttpRequest.newBuilder()
                        .uri(URI.create(baseUrl() + "/mcp"))
                        .header("Content-Type", "application/json")
                        .header("Accept", "application/json, text/event-stream")
                        .header("Authorization", "Bearer not-a-jwt")
                        .POST(HttpRequest.BodyPublishers.ofString(INITIALIZE_REQUEST)).build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(401);
    }

    @Test
    void restApi_keepsRequiringBasicAuth_nextToTheOpenMcpEndpoint() throws Exception {
        String system = uniqueName("system");
        deploy(system, "service", "DEV", "4.2.0", DeploymentState.SUCCESS);

        mockMvc.perform(get("/api/system/{system}/component/service/currentVersion/DEV", system).header("Authorization", BASIC_READ))
                .andExpect(status().isOk())
                .andExpect(content().string("4.2.0"));
        mockMvc.perform(get("/api/system/{system}/component/service/currentVersion/DEV", system))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void protectiveDefaults_reachTheStarter_andTheQueryTransactions() throws NoSuchMethodException {
        assertThat(mcpProperties.getSecurity().isAnonymousAccess()).isTrue();
        assertThat(mcpProperties.getLimits().getMaxConcurrentCalls()).isEqualTo(4);
        assertThat(mcpProperties.getTools().get("get_components").getMaxConcurrentCalls()).isEqualTo(2);
        assertThat(mcpProperties.getTools().get("find_deployments").getMaxConcurrentCalls()).isEqualTo(2);
        for (Method query : List.of(
                DeploymentHistoryQueries.class.getMethod("findDeployments", DeploymentFilters.class, long.class, int.class),
                DeploymentLogQueries.class.getMethod("getDeployedVersion", String.class, String.class, String.class),
                DeploymentLogQueries.class.getMethod("getComponents", String.class, String.class, boolean.class, long.class, int.class),
                DeploymentLogQueries.class.getMethod("getSystems"))) {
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

    private String baseUrl() {
        return "http://localhost:" + port;
    }

    /**
     * A real MCP client (MCP Java SDK, streamable HTTP) that, unlike {@link McpTestClient}, sends no credentials at
     * all, like an AI client configured with nothing but the URL.
     */
    private McpSyncClient connectAnonymously() {
        McpSyncClient client = McpClient.sync(HttpClientStreamableHttpTransport.builder(baseUrl()).endpoint("/mcp").build())
                .requestTimeout(Duration.ofSeconds(20))
                .initializationTimeout(Duration.ofSeconds(20))
                .build();
        client.initialize();
        return client;
    }

    private McpTestClient.ToolResult call(String tool, Map<String, Object> arguments) {
        try (McpSyncClient client = connectAnonymously()) {
            return new McpTestClient.ToolResult(client.callTool(new McpSchema.CallToolRequest(tool, arguments)));
        }
    }

    private JsonNode callSuccessfully(String tool, Map<String, Object> arguments) {
        return successful(call(tool, arguments));
    }

    private JsonNode successful(McpTestClient.ToolResult result) {
        assertThat(result.isError()).as("tool call failed: %s", result.text()).isFalse();
        return objectMapper.readTree(result.text());
    }

    private static JsonNode systemEntry(JsonNode systems, String name) {
        return systems.get("items").valueStream()
                .filter(item -> item.get("name").asString().equals(name))
                .findFirst()
                .orElseThrow(() -> new AssertionError("system " + name + " not listed"));
    }

    /**
     * The entries as component/environment/version; the environment is taken from the filters if it is one.
     */
    private static List<String> entries(JsonNode page) {
        JsonNode filters = page.get("filters");
        return page.get("items").valueStream()
                .map(item -> item.get("componentName").asString() + "/"
                        + (item.has("environment") ? item : filters).get("environment").asString() + "/"
                        + item.get("version").asString())
                .toList();
    }

    private HttpResponse<String> initializeAnonymously() throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl() + "/mcp"))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(INITIALIZE_REQUEST))
                .build();
        return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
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
