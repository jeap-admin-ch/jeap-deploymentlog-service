package ch.admin.bit.jeap.deploymentlog.web.api.docs;

import ch.admin.bit.jeap.deploymentlog.docgen.ConfluenceAdapter;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentState;
import ch.admin.bit.jeap.deploymentlog.domain.JiraIssueRemoteLinkRepository;
import ch.admin.bit.jeap.deploymentlog.jira.JiraWebClient;
import ch.admin.bit.jeap.security.restclient.JeapOAuth2RestClientBuilderFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * An instance in phase 3 of the cutover: Confluence off, the webhook on and the links on the Doc Service.
 */
class DocServiceLinksIT extends DocsApiTestBase {

    private static final DocServiceWebhookStub DOC_SERVICE = DocServiceWebhookStub.start();
    private static final String SITE_URL = "https://doc.example.com/site/deployments/";
    private static final String DETAILS_URL_PREFIX = SITE_URL + "deployment/?id=";

    @DynamicPropertySource
    static void docServiceOnly(DynamicPropertyRegistry registry) {
        registry.add("jeap.deploymentlog.documentation.confluence.enabled", () -> "false");
        registry.add("jeap.deploymentlog.documentation.links-target", () -> "doc-service");
        registry.add("jeap.deploymentlog.doc-service.webhook.enabled", () -> "true");
        registry.add("jeap.deploymentlog.doc-service.webhook.url", DOC_SERVICE::url);
        registry.add("jeap.deploymentlog.doc-service.webhook.client-registration", () -> "doc-service-webhook");
        registry.add("jeap.deploymentlog.doc-service.details-url-prefix", () -> DETAILS_URL_PREFIX);
        registry.add("jeap.deploymentlog.doc-service.site-url", () -> SITE_URL);
    }

    @TestBean
    private JeapOAuth2RestClientBuilderFactory restClientBuilderFactory;

    static JeapOAuth2RestClientBuilderFactory restClientBuilderFactory() {
        return DocServiceWebhookStub.restClientBuilderFactory("Bearer t");
    }
    @MockitoBean
    private JiraWebClient jiraWebClient;
    @MockitoSpyBean
    private ConfluenceAdapter confluenceAdapter;
    @Autowired
    private JiraIssueRemoteLinkRepository remoteLinkRepository;

    @BeforeEach
    void setUp() {
        DOC_SERVICE.reset();
    }

    @AfterAll
    static void stopDocService() {
        DOC_SERVICE.stop();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "plain                         | plain",
            "svc-prod-2026-10-20T12:33:05Z | svc-prod-2026-10-20T12%3A33%3A05Z",
            "a&b                           | a%26b",
            "a#b                           | a%23b",
            "'a b'                         | a%20b",
    })
    void theDeploymentLinkRedirectsToTheDetailsOnTheDocService(String suffix, String encodedSuffix) throws Exception {
        String prefix = uniqueName("svc");
        TestDeployment deployment = new TestDeployment(prefix + "-" + suffix, uniqueName("System"), "service",
                "1.0.0", "DEV", ZonedDateTime.now().minusMinutes(5), DeploymentState.STARTED,
                Set.of());
        recordDeployment(deployment);

        // Before the Doc Service has imported it, without any page lookup
        mockMvc.perform(get("/api/deployment-doc/{id}", deployment.externalId()))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION, DETAILS_URL_PREFIX + prefix + "-" + encodedSuffix));
    }

    @Test
    void theDeploymentLinkOfAnUnknownDeploymentIsNotFound() throws Exception {
        mockMvc.perform(get("/api/deployment-doc/{id}", uniqueName("unknown")))
                .andExpect(status().isNotFound());
    }

    @Test
    void recordingADeploymentWritesNoConfluencePage() throws Exception {
        recordDeployment(TestDeployment.of(uniqueName("System"), "service", "1.0.0", "DEV",
                ZonedDateTime.now().minusMinutes(5)).withJiraIssueKeys("NOCONF-1"));
        DOC_SERVICE.nextCall();
        DOC_SERVICE.nextCall();

        verifyNoInteractions(confluenceAdapter);
    }

    @Test
    void eachIssueLinkIsWrittenOnceToItsDocServicePage() throws Exception {
        String system = uniqueName("System");
        String issue = "LINKS-" + (1000 + (int) (Math.random() * 1000));
        String url = SITE_URL + "changes/links/" + issue.toLowerCase() + "/";

        recordDeployment(TestDeployment.of(system, "service", "1.0.0", "DEV",
                ZonedDateTime.now().minusMinutes(10)).withJiraIssueKeys(issue));
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                verify(jiraWebClient).upsertDeploymentLogIssueDocServiceRemoteLink(issue, url));
        await().atMost(Duration.ofSeconds(10)).until(() -> remoteLinkRepository.findWrittenUrl(issue).isPresent());

        // A second deployment of the issue finds its link written already
        recordDeployment(TestDeployment.of(system, "service", "1.0.1", "DEV",
                ZonedDateTime.now().minusMinutes(5)).withJiraIssueKeys(issue));
        Thread.sleep(500);

        verify(jiraWebClient, times(1)).upsertDeploymentLogIssueDocServiceRemoteLink(issue, url);
        verify(jiraWebClient, never()).upsertDeploymentLogIssuePageRemoteLink(anyString(), anyString());
        verify(jiraWebClient, never()).updateIssueWithConfluenceLink(anyString(), anyString());
        assertThat(remoteLinkRepository.findWrittenUrl(issue)).contains(url);
    }

    @Test
    void theRepairRewritesTheIssueLinksOfItsRangeRegardlessOfTheRecord() throws Exception {
        String system = uniqueName("System");
        String issue = "REPAIR-" + (1000 + (int) (Math.random() * 1000));
        String url = SITE_URL + "changes/repair/" + issue.toLowerCase() + "/";
        ZonedDateTime startedAt = ZonedDateTime.parse("2026-11-15T10:00:00+01:00[Europe/Zurich]");
        recordDeployment(TestDeployment.of(system, "service", "1.0.0", "DEV", startedAt).withJiraIssueKeys(issue));
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                verify(jiraWebClient).upsertDeploymentLogIssueDocServiceRemoteLink(issue, url));

        mockMvc.perform(post("/api/jobs/docgen/system/{system}/repairJiraLinks", system).param("from", "2026-11-01")
                        .param("to", "2026-12-01").header(HttpHeaders.AUTHORIZATION, BASIC_WRITE))
                .andExpect(status().isOk());

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                verify(jiraWebClient, times(2)).upsertDeploymentLogIssueDocServiceRemoteLink(issue, url));
        verify(jiraWebClient, never()).upsertDeploymentLogIssuePageRemoteLink(anyString(), anyString());
    }

    @Test
    void theRepairLeavesTheIssuesOutsideItsRange() throws Exception {
        String system = uniqueName("System");
        String issue = "OUTSIDE-" + (1000 + (int) (Math.random() * 1000));
        recordDeployment(TestDeployment.of(system, "service", "1.0.0", "DEV",
                ZonedDateTime.parse("2026-09-15T10:00:00+02:00[Europe/Zurich]")).withJiraIssueKeys(issue));
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                verify(jiraWebClient).upsertDeploymentLogIssueDocServiceRemoteLink(eq(issue), anyString()));

        mockMvc.perform(post("/api/jobs/docgen/system/{system}/repairJiraLinks", system).param("from", "2026-11-01")
                        .param("to", "2026-12-01").header(HttpHeaders.AUTHORIZATION, BASIC_WRITE))
                .andExpect(status().isOk());
        Thread.sleep(500);

        verify(jiraWebClient, times(1)).upsertDeploymentLogIssueDocServiceRemoteLink(eq(issue), anyString());
    }
}
