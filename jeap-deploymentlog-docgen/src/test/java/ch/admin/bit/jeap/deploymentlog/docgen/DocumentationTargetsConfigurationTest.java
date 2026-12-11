package ch.admin.bit.jeap.deploymentlog.docgen;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class DocumentationTargetsConfigurationTest {

    private static final String WEBHOOK_ON = "jeap.deploymentlog.doc-service.webhook.enabled=true";
    private static final String WEBHOOK_URL = "jeap.deploymentlog.doc-service.webhook.url=https://doc.example.com/doc-service/api/deployment-log/webhook";
    private static final String WEBHOOK_CLIENT = "jeap.deploymentlog.doc-service.webhook.client-registration=doc-service-webhook";
    private static final String DETAILS_URL_PREFIX = "jeap.deploymentlog.doc-service.details-url-prefix=https://doc.example.com/site/deployments/deployment/?id=";
    private static final String SITE_URL = "jeap.deploymentlog.doc-service.site-url=https://doc.example.com/site/deployments/";
    private static final String LINKS_TO_DOC_SERVICE = "jeap.deploymentlog.documentation.links-target=doc-service";
    private static final String CONFLUENCE_OFF = "jeap.deploymentlog.documentation.confluence.enabled=false";

    @Configuration
    @EnableConfigurationProperties
    @Import({DocumentationTargetProperties.class, DocServiceProperties.class, DocumentationTargetsConfiguration.class})
    static class TestConfig {
    }

    private final ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(TestConfig.class);

    @Test
    void defaultsKeepTodaysBehaviour() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            DocumentationTargetProperties targets = context.getBean(DocumentationTargetProperties.class);
            assertThat(targets.isConfluenceEnabled()).isTrue();
            assertThat(targets.getLinksTarget()).isEqualTo(DocumentationTargetProperties.LinksTarget.CONFLUENCE);
            DocServiceProperties docService = context.getBean(DocServiceProperties.class);
            assertThat(docService.getWebhook().isEnabled()).isFalse();
            assertThat(docService.getWebhook().getTimeout()).isEqualTo(Duration.ofSeconds(10));
        });
    }

    @Test
    void bindsEverySetting() {
        runner.withPropertyValues(CONFLUENCE_OFF, LINKS_TO_DOC_SERVICE,
                        WEBHOOK_ON, WEBHOOK_URL, WEBHOOK_CLIENT, DETAILS_URL_PREFIX, SITE_URL,
                        "jeap.deploymentlog.doc-service.webhook.timeout=PT3S")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    DocumentationTargetProperties targets = context.getBean(DocumentationTargetProperties.class);
                    assertThat(targets.isConfluenceEnabled()).isFalse();
                    assertThat(targets.isLinksTargetDocService()).isTrue();
                    DocServiceProperties docService = context.getBean(DocServiceProperties.class);
                    assertThat(docService.getWebhook().getUrl())
                            .isEqualTo("https://doc.example.com/doc-service/api/deployment-log/webhook");
                    assertThat(docService.getWebhook().getClientRegistration()).isEqualTo("doc-service-webhook");
                    assertThat(docService.getWebhook().getTimeout()).isEqualTo(Duration.ofSeconds(3));
                    assertThat(docService.getDetailsUrlPrefix())
                            .isEqualTo("https://doc.example.com/site/deployments/deployment/?id=");
                    assertThat(docService.getSiteUrl()).isEqualTo("https://doc.example.com/site/deployments/");
                });
    }

    @Test
    void bothTargetsCanRunAtOnce() {
        runner.withPropertyValues(WEBHOOK_ON, WEBHOOK_URL, WEBHOOK_CLIENT)
                .run(context -> assertThat(context).hasNotFailed());
    }

    @Test
    void refusesConfluenceOffWhileTheLinksStillPointToConfluence() {
        runner.withPropertyValues(CONFLUENCE_OFF, WEBHOOK_ON, WEBHOOK_URL, WEBHOOK_CLIENT, DETAILS_URL_PREFIX, SITE_URL)
                .run(context -> assertThat(context).getFailure().rootCause()
                        .hasMessageContaining("'jeap.deploymentlog.documentation.links-target' is still 'confluence'"));
    }

    @Test
    void refusesConfluenceOffWithoutAnyOtherTarget() {
        runner.withPropertyValues(CONFLUENCE_OFF)
                .run(context -> assertThat(context).getFailure().rootCause()
                        .hasMessageContaining("jeap.deploymentlog.documentation.links-target"));
    }

    @Test
    void refusesTheWebhookWithoutUrl() {
        runner.withPropertyValues(WEBHOOK_ON, WEBHOOK_CLIENT)
                .run(context -> assertThat(context).getFailure().rootCause()
                        .hasMessageContaining("jeap.deploymentlog.doc-service.webhook.url is not set"));
    }

    @Test
    void refusesTheWebhookWithoutClientRegistration() {
        runner.withPropertyValues(WEBHOOK_ON, WEBHOOK_URL)
                .run(context -> assertThat(context).getFailure().rootCause()
                        .hasMessageContaining("jeap.deploymentlog.doc-service.webhook.client-registration is not set"));
    }

    @Test
    void namesBothMissingWebhookSettings() {
        runner.withPropertyValues(WEBHOOK_ON)
                .run(context -> assertThat(context).getFailure().rootCause()
                        .hasMessageContaining("jeap.deploymentlog.doc-service.webhook.url and "
                                + "jeap.deploymentlog.doc-service.webhook.client-registration is not set"));
    }

    @Test
    void refusesLinksToTheDocServiceWhileTheWebhookIsOff() {
        runner.withPropertyValues(LINKS_TO_DOC_SERVICE, DETAILS_URL_PREFIX, SITE_URL)
                .run(context -> assertThat(context).getFailure().rootCause()
                        .hasMessageContaining("the Doc Service webhook is off"));
    }

    @Test
    void refusesLinksToTheDocServiceWithoutDetailsUrlPrefix() {
        runner.withPropertyValues(LINKS_TO_DOC_SERVICE, WEBHOOK_ON, WEBHOOK_URL, WEBHOOK_CLIENT, SITE_URL)
                .run(context -> assertThat(context).getFailure().rootCause()
                        .hasMessageContaining("jeap.deploymentlog.doc-service.details-url-prefix is not set"));
    }

    @Test
    void refusesLinksToTheDocServiceWithoutSiteUrl() {
        runner.withPropertyValues(LINKS_TO_DOC_SERVICE, WEBHOOK_ON, WEBHOOK_URL, WEBHOOK_CLIENT, DETAILS_URL_PREFIX)
                .run(context -> assertThat(context).getFailure().rootCause()
                        .hasMessageContaining("jeap.deploymentlog.doc-service.site-url is not set"));
    }

    @Test
    void refusesADetailsUrlPrefixWithoutTheQueryParameter() {
        runner.withPropertyValues(LINKS_TO_DOC_SERVICE, WEBHOOK_ON, WEBHOOK_URL, WEBHOOK_CLIENT, SITE_URL,
                        "jeap.deploymentlog.doc-service.details-url-prefix=https://doc.example.com/site/deployments/deployment/")
                .run(context -> assertThat(context).getFailure().rootCause()
                        .hasMessageContaining("must end in '?id='"));
    }
}
