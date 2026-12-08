package ch.admin.bit.jeap.deploymentlog.docgen.view;

import ch.admin.bit.jeap.deploymentlog.docgen.DocumentationGeneratorProperties;
import ch.admin.bit.jeap.deploymentlog.jira.JiraWebClientProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Full URLs of the external systems a deployment refers to, built from the service's own configuration so that no
 * consumer needs it.
 */
@Component
@RequiredArgsConstructor
public class ExternalLinks {

    private final JiraWebClientProperties jiraProperties;
    private final DocumentationGeneratorProperties documentationGeneratorProperties;

    /**
     * @return the issue's browse URL, null without a configured Jira URL
     */
    public String jiraIssueUrl(String issueKey) {
        return jiraIssueUrl(jiraProperties.getUrl(), issueKey);
    }

    /**
     * @return the issue's browse URL on the Jira at {@code jiraUrl}, null without a Jira URL
     */
    public static String jiraIssueUrl(String jiraUrl, String issueKey) {
        if (!StringUtils.hasText(jiraUrl)) {
            return null;
        }
        return withTrailingSlash(jiraUrl) + "browse/" + issueKey;
    }

    /**
     * @return the change's URL, null without a change or without a configured
     * {@code remedy-change-link-root-url}
     */
    public String remedyChangeUrl(String remedyChangeId) {
        if (remedyChangeId == null || !StringUtils.hasText(documentationGeneratorProperties.getRemedyChangeLinkRootUrl())) {
            return null;
        }
        return documentationGeneratorProperties.getRemedyChangeLinkRootUrlWithTrailingSlash() + remedyChangeId;
    }

    /**
     * @return the configuration the links are built from: links in stored content are outdated when it changes
     */
    public String configuration() {
        return "jira=" + jiraProperties.getUrl() + "|remedy=" + documentationGeneratorProperties.getRemedyChangeLinkRootUrl();
    }

    private static String withTrailingSlash(String url) {
        return url.endsWith("/") ? url : url + "/";
    }
}
