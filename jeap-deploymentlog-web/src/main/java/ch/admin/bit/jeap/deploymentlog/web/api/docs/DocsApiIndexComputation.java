package ch.admin.bit.jeap.deploymentlog.web.api.docs;

import ch.admin.bit.jeap.db.tx.RetryOnDatabaseFailover;
import ch.admin.bit.jeap.db.tx.TransactionalReadReplica;
import ch.admin.bit.jeap.deploymentlog.docgen.JiraIssueKey;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentRepository;
import ch.admin.bit.jeap.deploymentlog.domain.SystemRepository;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.JiraProjectIndexDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.JiraProjectIssuesDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.SystemIndexDto;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.SortedSet;
import java.util.TreeSet;


/**
 * Computes the systems and Jira projects indexes: for {@link DocsApiIndexes}' background refresh on the read replica
 * with a timeout of its own ({@code index-refresh-timeout-seconds}), as no request waits for it, and for the requests
 * computing them in their own read transaction ({@link DocsApiReader}).
 */
@Component
@RequiredArgsConstructor
class DocsApiIndexComputation {

    static final String REFRESH_TIMEOUT_SECONDS = "${jeap.deploymentlog.docs-api.index-refresh-timeout-seconds:600}";

    private final SystemRepository systemRepository;
    private final DeploymentRepository deploymentRepository;
    private final DocsApiDtoFactory dtoFactory;
    private final DocsApiEtagSupport etagSupport;

    @TransactionalReadReplica(timeoutString = REFRESH_TIMEOUT_SECONDS)
    @RetryOnDatabaseFailover
    public SystemIndexDto systemIndex() {
        return buildSystemIndex();
    }

    @TransactionalReadReplica(timeoutString = REFRESH_TIMEOUT_SECONDS)
    @RetryOnDatabaseFailover
    public JiraProjectIndexDto jiraProjectIndex() {
        return buildJiraProjectIndex();
    }

    /**
     * The one computation of the systems index, also for the requests computing it ({@link DocsApiReader}): a stored
     * and a computed index must be byte-identical. In the caller's transaction.
     */
    public SystemIndexDto buildSystemIndex() {
        return dtoFactory.systemIndex(systemRepository.findAllWithAliases());
    }

    /**
     * The one computation of the Jira projects index, as {@link #buildSystemIndex()}. Computes every project's issues
     * resource, for its entity tag, one project at a time, as {@link DocsApiReader#readJiraProjectIssues} does for a
     * single project: the index costs as much as reading them all, but never holds more than one project's
     * deployments in memory at once, however many projects or deployments there are in total.
     */
    public JiraProjectIndexDto buildJiraProjectIndex() {
        return new JiraProjectIndexDto(distinctProjectKeys().stream()
                .map(this::jiraProjectIndexEntry)
                .toList());
    }

    /**
     * @return every project key named by a changelog's Jira issue keys, derived from a flat projection of the keys
     * themselves rather than from the deployments, which are loaded one project at a time only
     */
    private SortedSet<String> distinctProjectKeys() {
        SortedSet<String> projectKeys = new TreeSet<>();
        for (String issueKey : deploymentRepository.findDistinctJiraIssueKeys()) {
            JiraIssueKey.parse(issueKey).ifPresent(parsed -> projectKeys.add(parsed.projectKey()));
        }
        return projectKeys;
    }

    private JiraProjectIndexDto.JiraProjectEntryDto jiraProjectIndexEntry(String projectKey) {
        JiraProjectIssuesDto project = dtoFactory.jiraProjects(
                        deploymentRepository.findAllDeploymentsWithJiraIssuesOfProject(projectKey), projectKey::equals)
                .get(projectKey);
        return new JiraProjectIndexDto.JiraProjectEntryDto(projectKey, project.issues().size(),
                etagSupport.entityTagOf(project), DocsApiPaths.jiraProjectIssuesPath(projectKey));
    }
}
