package ch.admin.bit.jeap.deploymentlog.web.api.docs;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Every resource {@code docs/docs-api.md} documents exists in the OpenAPI group of the docs API, and the other way
 * round.
 */
@TestPropertySource(properties = "jeap.swagger.status=OPEN")
class DocsApiOpenApiIT extends DocsApiTestBase {

    private static final Path DOCUMENTATION = Path.of("..", "docs", "docs-api.md");
    private static final Pattern DOCUMENTED_RESOURCE = Pattern.compile("`GET (/docs-api[^`?\\s]*)");

    @Test
    void theDocumentedResources_areTheResourcesOfTheOpenApiGroup() throws Exception {
        Set<String> documented = new TreeSet<>();
        Matcher matcher = DOCUMENTED_RESOURCE.matcher(Files.readString(DOCUMENTATION));
        while (matcher.find()) {
            documented.add(matcher.group(1));
        }

        String body = mockMvc.perform(get("/api-docs/DeploymentLog-Service-Docs-API"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode paths = objectMapper.readTree(body).get("paths");
        Set<String> published = new TreeSet<>();
        paths.propertyNames().forEach(path -> {
            assertThat(paths.get(path).propertyNames()).as(path + " is read-only").containsExactly("get");
            published.add(path);
        });

        assertThat(documented).isNotEmpty().isEqualTo(published);
    }
}
