package ch.admin.bit.jeap.deploymentlog.docgen.service;

import ch.admin.bit.jeap.deploymentlog.docgen.DocServiceLinks;
import ch.admin.bit.jeap.deploymentlog.docgen.DocumentationTargetProperties;
import ch.admin.bit.jeap.deploymentlog.docgen.DocumentationTransactionRunner;
import ch.admin.bit.jeap.deploymentlog.docgen.JiraAdapter;
import ch.admin.bit.jeap.deploymentlog.docgen.JiraIssueKey;
import ch.admin.bit.jeap.deploymentlog.domain.Changelog;
import ch.admin.bit.jeap.deploymentlog.domain.Deployment;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentRecordedEvent;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentRepository;
import ch.admin.bit.jeap.deploymentlog.domain.JiraIssueRemoteLinkRepository;
import ch.admin.bit.jeap.deploymentlog.domain.SystemRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.ZonedDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static net.logstash.logback.argument.StructuredArguments.value;

/**
 * Writes the Jira issue links that point to the Doc Service, while the links target is {@code doc-service}.
 * <p>
 * The links are written when a deployment that references the issues is recorded, not by the Confluence page
 * generation, which does not run while Confluence is off. Each issue keeps its one link: the link's identity is the
 * same as the Confluence link's, so writing it overwrites a link to Confluence. A link is written only when its URL
 * differs from the one last written for the issue, so after the links target moved, each issue's link is rewritten
 * once, the next time a deployment references the issue. The repair writes the links regardless.
 * <p>
 * A failed write is logged and counted, and never fails the recording.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class JiraRemoteLinkWriter {

    private static final String ISSUE_KEY = "jiraIssueKey";

    private final DocumentationTargetProperties targets;
    private final DocServiceLinks links;
    private final JiraAdapter jiraAdapter;
    private final JiraIssueRemoteLinkRepository remoteLinkRepository;
    private final DeploymentRepository deploymentRepository;
    private final SystemRepository systemRepository;
    private final DocumentationTransactionRunner transactionRunner;
    private final DocgenTaskDispatcher dispatcher;

    /**
     * Only a deployment's start names its changelog; an undeployment has none, and a final state adds no issue.
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    void onDeploymentRecorded(DeploymentRecordedEvent event) {
        if (!targets.isLinksTargetDocService() || event.type() != DeploymentRecordedEvent.Type.STARTED) {
            return;
        }
        UUID deploymentId = event.deploymentId();
        try {
            dispatcher.submitBackground("doc-service-jira-links:" + deploymentId,
                    () -> writeLinksOfDeployment(deploymentId));
        } catch (TaskRejectedException ex) {
            log.warn("Docgen queue is full; not writing the Jira issue links of deployment {}. Run the Jira link repair "
                    + "for its system and day to write them", value("deploymentId", deploymentId));
        }
    }

    /**
     * Writes the links of the issues the deployments of a system in the date range reference, to their Doc Service
     * URL, whether or not they were written before. Legacy per-deployment links are not touched.
     */
    public void triggerRepair(String systemName, ZonedDateTime from, ZonedDateTime to) {
        dispatcher.submitBackground("doc-service-jira-links:" + systemName.toLowerCase(Locale.ROOT) + ":" + from + ":"
                + to, () -> repair(systemName, from, to));
    }

    void writeLinksOfDeployment(UUID deploymentId) {
        try {
            List<JiraIssueKey.Parsed> issueKeys = transactionRunner.run(() -> deploymentRepository.findById(deploymentId)
                    .map(JiraRemoteLinkWriter::issueKeysOf)
                    .orElse(List.of()));
            issueKeys.forEach(issueKey -> write(issueKey, false));
        } catch (Exception ex) {
            log.warn("Failed to write the Jira issue links of deployment {}", value("deploymentId", deploymentId), ex);
        }
    }

    void repair(String systemName, ZonedDateTime from, ZonedDateTime to) {
        try {
            List<JiraIssueKey.Parsed> issueKeys = transactionRunner.run(() -> systemRepository.findByNameIgnoreCase(systemName)
                    .map(system -> deploymentRepository.findAllDeploymentsForSystemStartedBetween(system, from, to)
                            .stream()
                            .flatMap(deployment -> issueKeysOf(deployment).stream())
                            .distinct()
                            .sorted(Comparator.comparing(JiraIssueKey.Parsed::issueKey))
                            .toList())
                    .orElseGet(() -> {
                        log.warn("Jira link repair: system '{}' not found", systemName);
                        return List.of();
                    }));
            log.info("Jira link repair: writing the Doc Service links of {} issues of system '{}' between {} and {}",
                    issueKeys.size(), systemName, from, to);
            issueKeys.forEach(issueKey -> write(issueKey, true));
        } catch (Exception ex) {
            log.warn("Jira link repair failed for system '{}' between {} and {}", systemName, from, to, ex);
        }
    }

    /**
     * Writes one issue's link. A failure is logged and stops neither the deployment's nor the repair's other issues;
     * the link is written the next time a deployment names the issue, or by a repair.
     */
    private void write(JiraIssueKey.Parsed issueKey, boolean regardlessOfRecord) {
        try {
            writeOrSkip(issueKey, regardlessOfRecord);
        } catch (Exception ex) {
            log.warn("Failed to write the Doc Service link of Jira issue {}; it is written the next time a deployment "
                    + "names the issue, or by the Jira link repair", value(ISSUE_KEY, issueKey.issueKey()), ex);
        }
    }

    private void writeOrSkip(JiraIssueKey.Parsed issueKey, boolean regardlessOfRecord) {
        String url = links.jiraIssuePageUrl(issueKey);
        String key = issueKey.issueKey();
        if (!regardlessOfRecord) {
            Optional<String> written = remoteLinkRepository.findWrittenUrl(key);
            if (written.isPresent() && Objects.equals(written.get(), url)) {
                log.debug("Jira issue {} already links to {}", value(ISSUE_KEY, key), url);
                return;
            }
        }
        if (jiraAdapter.updateIssueDocServiceRemoteLink(key, url)) {
            remoteLinkRepository.recordWritten(key, url, ZonedDateTime.now());
        }
    }

    private static List<JiraIssueKey.Parsed> issueKeysOf(Deployment deployment) {
        Changelog changelog = deployment.getChangelog();
        return changelog == null ? List.of() : JiraIssueKey.parseAll(changelog.getJiraIssueKeys());
    }
}
