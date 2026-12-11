package ch.admin.bit.jeap.deploymentlog.docgen;

import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import jakarta.annotation.PostConstruct;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Where the deployment documentation goes while it moves from Confluence to the jEAP Doc Service. Both settings are
 * transitional: they go away together with the Confluence integration.
 * <p>
 * Confluence publication and the Doc Service webhook ({@link DocServiceProperties}) are switched independently, so
 * that both targets can be fed at once. The links target decides where the deployment link
 * ({@code GET /api/deployment-doc/{id}}) and the Jira issue links point.
 */
@Data
@Configuration
@ConfigurationProperties(prefix = "jeap.deploymentlog.documentation")
@Slf4j
public class DocumentationTargetProperties {

    private Confluence confluence = new Confluence();

    /**
     * Where the deployment link and the Jira issue links written from now on point.
     */
    private LinksTarget linksTarget = LinksTarget.CONFLUENCE;

    @PostConstruct
    void init() {
        log.info("Documentation targets: Confluence publication {}, links target {}",
                isConfluenceEnabled() ? "on" : "off", linksTarget);
    }

    public boolean isConfluenceEnabled() {
        return confluence.isEnabled();
    }

    public boolean isLinksTargetDocService() {
        return linksTarget == LinksTarget.DOC_SERVICE;
    }

    @Data
    public static class Confluence {

        /**
         * Generates and publishes the Confluence pages, and runs their repair and housekeeping. Off, no Confluence
         * request is sent and no page tracking is written.
         */
        private boolean enabled = true;
    }

    public enum LinksTarget {
        /** Links point to the Confluence pages, as before. */
        CONFLUENCE,
        /** Links point to the deployment site of the Doc Service. */
        DOC_SERVICE
    }
}
