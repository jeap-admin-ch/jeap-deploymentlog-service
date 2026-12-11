package ch.admin.bit.jeap.deploymentlog.web.docservice;

import ch.admin.bit.jeap.deploymentlog.docgen.DocServiceProperties;
import ch.admin.bit.jeap.security.restclient.JeapOAuth2RestClientBuilderFactory;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import static net.logstash.logback.argument.StructuredArguments.value;

/**
 * Calls the Doc Service's deployment-log webhook. The call is not retried: a lost call is caught up by the Doc
 * Service's scheduled import, which revalidates the recent days every hour.
 */
@Slf4j
class DocServiceWebhookClient {

    private final RestClient restClient;
    private final String webhookUrl;

    DocServiceWebhookClient(JeapOAuth2RestClientBuilderFactory restClientBuilderFactory,
                            DocServiceProperties properties) {
        DocServiceProperties.Webhook webhook = properties.getWebhook();
        this.webhookUrl = webhook.getUrl();
        ClientHttpRequestFactory requestFactory = ClientHttpRequestFactoryBuilder.simple()
                .withCustomizer(factory -> {
                    factory.setConnectTimeout(webhook.getTimeout());
                    factory.setReadTimeout(webhook.getTimeout());
                })
                .build();
        this.restClient = restClientBuilderFactory.createForClientRegistryId(webhook.getClientRegistration())
                .requestFactory(requestFactory)
                .build();
    }

    /**
     * Calls the webhook. A failure is logged as a warning and never thrown.
     */
    void notify(DocServiceWebhookPayload payload) {
        try {
            restClient.post()
                    .uri(webhookUrl)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(payload)
                    .retrieve()
                    .toBodilessEntity();
            log.info("Notified the Doc Service of {} of deployment {} with event ID {}", payload.type(),
                    value("externalId", payload.deployment().externalId()), payload.eventId());
        } catch (Exception e) {
            log.warn("Could not notify the Doc Service at '{}' of {} of deployment {}: {}. Its scheduled import "
                            + "catches up.", webhookUrl, payload.type(),
                    value("externalId", payload.deployment().externalId()), e.getMessage());
        }
    }
}
