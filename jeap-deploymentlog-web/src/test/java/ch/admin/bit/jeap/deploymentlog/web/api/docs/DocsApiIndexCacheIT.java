package ch.admin.bit.jeap.deploymentlog.web.api.docs;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.TestPropertySource;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@TestPropertySource(properties = "jeap.deploymentlog.docs-api.index-cache-ttl=PT1H")
class DocsApiIndexCacheIT extends DocsApiTestBase {

    private static final ZonedDateTime T0 = ZonedDateTime.of(2027, 1, 4, 10, 0, 0, 0, ZoneOffset.UTC);

    @Test
    void theIndexes_areServedFromTheCacheWithinItsTimeToLive_includingTheirNotModified() throws Exception {
        for (String index : new String[]{"/docs-api/systems", "/docs-api/jira-projects"}) {
            String etag = etagOf(index);
            String system = uniqueName("System");
            recordDeployment(TestDeployment.of(system, "service", "1.0.0", "DEV", T0).withJiraIssueKeys("CACHE-1"));

            assertThat(etagOf(index)).as(index + " is cached").isEqualTo(etag);
            String body = mockMvc.perform(get(index).with(authentication(tokenWithDocumentationRead())))
                    .andReturn().getResponse().getContentAsString();
            assertThat(body).doesNotContain(system);
            mockMvc.perform(get(index).with(authentication(tokenWithDocumentationRead()))
                            .header(HttpHeaders.IF_NONE_MATCH, etag))
                    .andExpect(status().isNotModified())
                    .andExpect(content().string(""));
        }
    }
}
