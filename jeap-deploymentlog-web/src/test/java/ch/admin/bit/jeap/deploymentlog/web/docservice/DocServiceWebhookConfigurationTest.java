package ch.admin.bit.jeap.deploymentlog.web.docservice;

import ch.admin.bit.jeap.deploymentlog.docgen.DocServiceProperties;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.RecordedDeploymentReader;
import ch.admin.bit.jeap.security.restclient.JeapOAuth2RestClientBuilderFactory;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DocServiceWebhookConfigurationTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(DocServiceWebhookConfiguration.class)
            .withBean(DocServiceProperties.class, DocServiceWebhookConfigurationTest::webhookProperties)
            .withBean(RecordedDeploymentReader.class, () -> mock(RecordedDeploymentReader.class))
            .withBean(JeapOAuth2RestClientBuilderFactory.class, DocServiceWebhookConfigurationTest::restClientBuilderFactory);

    @Test
    void createsNoWebhookBeansByDefault() {
        contextRunner.run(context -> assertThat(context)
                .hasNotFailed()
                .doesNotHaveBean(DocServiceWebhookListener.class)
                .doesNotHaveBean(DocServiceWebhookClient.class));
    }

    @Test
    void createsNoWebhookBeansWhileTheWebhookIsOff() {
        contextRunner.withPropertyValues("jeap.deploymentlog.doc-service.webhook.enabled=false")
                .run(context -> assertThat(context)
                        .hasNotFailed()
                        .doesNotHaveBean(DocServiceWebhookListener.class));
    }

    @Test
    void createsTheWebhookBeansWhileTheWebhookIsOn() {
        contextRunner.withPropertyValues("jeap.deploymentlog.doc-service.webhook.enabled=true")
                .run(context -> assertThat(context)
                        .hasNotFailed()
                        .hasSingleBean(DocServiceWebhookListener.class)
                        .hasSingleBean(DocServiceWebhookClient.class));
    }

    private static DocServiceProperties webhookProperties() {
        DocServiceProperties properties = new DocServiceProperties();
        properties.getWebhook().setUrl("https://doc.example.com/doc-service/api/deployment-log/webhook");
        properties.getWebhook().setClientRegistration("doc-service");
        return properties;
    }

    private static JeapOAuth2RestClientBuilderFactory restClientBuilderFactory() {
        JeapOAuth2RestClientBuilderFactory factory = mock(JeapOAuth2RestClientBuilderFactory.class);
        when(factory.createForClientRegistryId(anyString())).thenAnswer(invocation -> RestClient.builder());
        return factory;
    }
}
