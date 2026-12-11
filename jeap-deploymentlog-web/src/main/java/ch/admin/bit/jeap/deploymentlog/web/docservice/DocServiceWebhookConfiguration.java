package ch.admin.bit.jeap.deploymentlog.web.docservice;

import ch.admin.bit.jeap.deploymentlog.docgen.DocServiceProperties;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.RecordedDeploymentReader;
import ch.admin.bit.jeap.security.restclient.JeapOAuth2RestClientBuilderFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.time.Clock;

/**
 * The webhook call to the Doc Service, present only while {@code jeap.deploymentlog.doc-service.webhook.enabled} is
 * on, independently of the Confluence publication. The URL and the client registration are checked at startup by
 * the documentation targets' configuration.
 */
@Configuration
@ConditionalOnProperty(name = "jeap.deploymentlog.doc-service.webhook.enabled", havingValue = "true")
class DocServiceWebhookConfiguration {

    // A burst of recordings beyond this is dropped with a warning; the Doc Service's hourly import catches up
    private static final int QUEUE_CAPACITY = 1000;

    @Bean
    DocServiceWebhookClient docServiceWebhookClient(JeapOAuth2RestClientBuilderFactory restClientBuilderFactory,
                                                    DocServiceProperties properties) {
        return new DocServiceWebhookClient(restClientBuilderFactory, properties);
    }

    @Bean
    DocServiceWebhookListener docServiceWebhookListener(RecordedDeploymentReader reader,
                                                        DocServiceWebhookClient client) {
        return new DocServiceWebhookListener(reader, client, webhookExecutor(), Clock.systemDefaultZone());
    }

    /**
     * One thread of its own, so that the calls keep the order of the recordings and never hold up a request. Not a
     * bean on purpose: an executor bean makes Spring Boot back off from its application task executor, which the
     * documentation generation uses. The listener shuts it down.
     */
    private static ThreadPoolTaskExecutor webhookExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix("doc-service-webhook-");
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.setQueueCapacity(QUEUE_CAPACITY);
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(10);
        executor.initialize();
        return executor;
    }
}
