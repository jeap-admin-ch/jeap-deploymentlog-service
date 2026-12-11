package ch.admin.bit.jeap.deploymentlog.docgen;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * The jEAP Doc Service this instance feeds: the webhook it calls after recording a deployment, and the URLs of the
 * deployment site its links point to. The webhook switch stays when the Confluence integration is removed; an
 * instance without a Doc Service keeps it off.
 */
@Data
@Configuration
@ConfigurationProperties(prefix = "jeap.deploymentlog.doc-service")
public class DocServiceProperties {

    private Webhook webhook = new Webhook();

    /**
     * The URL of the deployment site's details page up to its query value, ending in {@code ?id=}, e.g.
     * {@code https://doc.example.com/site/deployments/deployment/?id=}. The deployment link appends the
     * percent-encoded external ID. Required while the links target is {@code doc-service}.
     */
    private String detailsUrlPrefix;

    /**
     * The root URL of the deployment site, e.g. {@code https://doc.example.com/site/deployments/}. The Jira issue
     * links point to the issue pages below it. Required while the links target is {@code doc-service}.
     */
    private String siteUrl;

    @Data
    public static class Webhook {

        /**
         * Calls the Doc Service's deployment-log webhook when a deployment starts, an undeployment is recorded and
         * when the final state of either is recorded. Requires the URL and the client registration.
         */
        private boolean enabled = false;

        /**
         * The URL of the Doc Service's webhook, e.g. {@code https://doc.example.com/doc-service/api/deployment-log/webhook}.
         */
        private String url;

        /**
         * The Spring Security OAuth2 client registration the webhook is called with. Its token must carry the role
         * {@code deployment-log-notifications} / {@code write} of the Doc Service.
         */
        private String clientRegistration;

        /**
         * Connect and read timeout of the call.
         */
        private Duration timeout = Duration.ofSeconds(10);
    }
}
