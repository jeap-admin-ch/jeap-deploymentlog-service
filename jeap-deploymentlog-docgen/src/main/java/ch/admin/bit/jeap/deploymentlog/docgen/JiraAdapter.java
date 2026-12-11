package ch.admin.bit.jeap.deploymentlog.docgen;

import ch.admin.bit.jeap.deploymentlog.jira.JiraIssueNotFoundException;
import ch.admin.bit.jeap.deploymentlog.jira.JiraWebClient;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import static net.logstash.logback.argument.StructuredArguments.value;

@Component
@Slf4j
public class JiraAdapter {

    private final JiraWebClient jiraWebClient;
    private final Counter remoteLinkErrorCounter;

    public JiraAdapter(JiraWebClient jiraWebClient, MeterRegistry meterRegistry) {
        this.jiraWebClient = jiraWebClient;
        this.remoteLinkErrorCounter = meterRegistry.counter("deploymentlog.docgen.jiraissuelink.error");
    }

    /**
     * @return whether Jira accepted the link; failures are logged and counted, not thrown
     */
    public boolean updateIssuePageRemoteLink(String jiraIssueKey, String pageId) {
        try {
            jiraWebClient.upsertDeploymentLogIssuePageRemoteLink(jiraIssueKey, pageId);
            return true;
        } catch (JiraIssueNotFoundException ex) {
            log.warn("Skipping stable DeploymentLog issue page link because Jira issue {} does not exist or is not visible",
                    value("jiraIssueKey", ex.getIssueKey()));
        } catch (Exception ex) {
            remoteLinkErrorCounter.increment();
            log.warn("Failed to update stable DeploymentLog issue page link for Jira issue {}",
                    value("jiraIssueKey", jiraIssueKey), ex);
        }
        return false;
    }

    /**
     * Writes the issue's stable link pointing to the Doc Service.
     *
     * @return whether Jira accepted the link; failures are logged and counted, not thrown
     */
    public boolean updateIssueDocServiceRemoteLink(String jiraIssueKey, String url) {
        try {
            jiraWebClient.upsertDeploymentLogIssueDocServiceRemoteLink(jiraIssueKey, url);
            return true;
        } catch (JiraIssueNotFoundException ex) {
            log.warn("Skipping the Doc Service issue link because Jira issue {} does not exist or is not visible",
                    value("jiraIssueKey", ex.getIssueKey()));
        } catch (Exception ex) {
            remoteLinkErrorCounter.increment();
            log.warn("Failed to update the Doc Service issue link for Jira issue {}",
                    value("jiraIssueKey", jiraIssueKey), ex);
        }
        return false;
    }
}
