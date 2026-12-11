package ch.admin.bit.jeap.deploymentlog.docgen;

import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * Refuses to start with a combination of the documentation targets that cannot work, naming the settings to change.
 */
@Configuration
class DocumentationTargetsConfiguration {

    static final String WEBHOOK_PREFIX = "jeap.deploymentlog.doc-service.webhook.";
    static final String DOC_SERVICE_PREFIX = "jeap.deploymentlog.doc-service.";
    static final String LINKS_TARGET = "jeap.deploymentlog.documentation.links-target";
    static final String CONFLUENCE_ENABLED = "jeap.deploymentlog.documentation.confluence.enabled";
    static final String DETAILS_URL_SUFFIX = "?id=";

    DocumentationTargetsConfiguration(DocumentationTargetProperties targets, DocServiceProperties docService) {
        check(targets, docService);
    }

    static void check(DocumentationTargetProperties targets, DocServiceProperties docService) {
        if (!targets.isConfluenceEnabled() && !targets.isLinksTargetDocService()) {
            throw new IllegalStateException("Confluence publication is off ('" + CONFLUENCE_ENABLED + "' is false), but '"
                    + LINKS_TARGET + "' is still 'confluence': the deployment link and the Jira issue links of every "
                    + "new deployment would point to Confluence pages that are no longer generated. Set '"
                    + LINKS_TARGET + "' to 'doc-service', or switch Confluence publication on again.");
        }
        DocServiceProperties.Webhook webhook = docService.getWebhook();
        if (webhook.isEnabled()) {
            List<String> missing = new ArrayList<>();
            if (!StringUtils.hasText(webhook.getUrl())) {
                missing.add(WEBHOOK_PREFIX + "url");
            }
            if (!StringUtils.hasText(webhook.getClientRegistration())) {
                missing.add(WEBHOOK_PREFIX + "client-registration");
            }
            if (!missing.isEmpty()) {
                throw new IllegalStateException("The Doc Service webhook is enabled with '" + WEBHOOK_PREFIX
                        + "enabled', but " + String.join(" and ", missing) + " is not set. Configure it, or switch "
                        + "the webhook off.");
            }
        }
        if (targets.isLinksTargetDocService()) {
            if (!webhook.isEnabled()) {
                throw new IllegalStateException("'" + LINKS_TARGET + "' is 'doc-service', but the Doc Service webhook "
                        + "is off: the Doc Service would not learn of new deployments. Set '" + WEBHOOK_PREFIX
                        + "enabled' to true, or keep the links target on 'confluence'.");
            }
            List<String> missing = new ArrayList<>();
            if (!StringUtils.hasText(docService.getDetailsUrlPrefix())) {
                missing.add(DOC_SERVICE_PREFIX + "details-url-prefix");
            }
            if (!StringUtils.hasText(docService.getSiteUrl())) {
                missing.add(DOC_SERVICE_PREFIX + "site-url");
            }
            if (!missing.isEmpty()) {
                throw new IllegalStateException("'" + LINKS_TARGET + "' is 'doc-service', but "
                        + String.join(" and ", missing) + " is not set. Configure it, or keep the links target on "
                        + "'confluence'.");
            }
            if (!docService.getDetailsUrlPrefix().endsWith(DETAILS_URL_SUFFIX)) {
                throw new IllegalStateException("'" + DOC_SERVICE_PREFIX + "details-url-prefix' must end in '"
                        + DETAILS_URL_SUFFIX + "', the query parameter the external ID is appended to, but is '"
                        + docService.getDetailsUrlPrefix() + "'.");
            }
        }
    }
}
