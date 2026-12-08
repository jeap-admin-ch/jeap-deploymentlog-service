package ch.admin.bit.jeap.deploymentlog.web.api.docs;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class EnvironmentsDocsApiIT extends DocsApiTestBase {

    private static final String ENVIRONMENTS = "/docs-api/environments";

    @Test
    void environments_areListedInStagingOrderWithTheStagesOfTheVersionFlows() throws Exception {
        mockMvc.perform(get(ENVIRONMENTS).with(authentication(tokenWithDocumentationRead())))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-cache"))
                .andExpect(jsonPath("$.environments[0].name").value("DEV"))
                .andExpect(jsonPath("$.environments[0].development").value(true))
                .andExpect(jsonPath("$.environments[-1:].name").value("PROD"))
                .andExpect(jsonPath("$.environments[-1:].productive").value(true))
                .andExpect(jsonPath("$.versionFlowStart").value("DEV"))
                .andExpect(jsonPath("$.versionFlowEnd").value("PROD"));
    }

    @Test
    void environments_areStronglyTaggedAndNotModifiedForAMatchingIfNoneMatch() throws Exception {
        String etag = etagOf(ENVIRONMENTS);
        assertThat(etag).matches("\"sha256:[0-9a-f]{64}\"");

        mockMvc.perform(get(ENVIRONMENTS).with(authentication(tokenWithDocumentationRead()))
                        .header(HttpHeaders.IF_NONE_MATCH, etag))
                .andExpect(status().isNotModified())
                .andExpect(header().string(HttpHeaders.ETAG, etag))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-cache"))
                .andExpect(content().string(""));
    }

    @Test
    void environments_withAnotherEntityTag_areDeliveredInFull() throws Exception {
        mockMvc.perform(get(ENVIRONMENTS).with(authentication(tokenWithDocumentationRead()))
                        .header(HttpHeaders.IF_NONE_MATCH, "\"sha256:0\""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.environments").isArray());
    }
}
