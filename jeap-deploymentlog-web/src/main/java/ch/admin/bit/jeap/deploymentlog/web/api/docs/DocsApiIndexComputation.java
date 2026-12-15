package ch.admin.bit.jeap.deploymentlog.web.api.docs;

import ch.admin.bit.jeap.db.tx.RetryOnDatabaseFailover;
import ch.admin.bit.jeap.db.tx.TransactionalReadReplica;
import ch.admin.bit.jeap.deploymentlog.docgen.JiraIssueKey;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentRepository;
import ch.admin.bit.jeap.deploymentlog.domain.SystemRepository;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.JiraProjectIndexDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.JiraProjectIssuesDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.SystemIndexDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.SystemIndexDto.SystemIndexEntryDto;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.BooleanSupplier;


/**
 * Computes the systems and Jira projects indexes: for {@link DocsApiIndexes}' background refresh on the read replica
 * with a timeout of its own ({@code index-refresh-timeout-seconds}), as no request waits for it, and for the requests
 * computing them in their own read transaction ({@link DocsApiReader}).
 * <p>
 * The background refresh can be stopped between two systems or Jira projects ({@link RefreshStopped}), so that it
 * ends while the data source is still open when the instance shuts down.
 */
@Component
@RequiredArgsConstructor
class DocsApiIndexComputation {

    static final String REFRESH_TIMEOUT_SECONDS = "${jeap.deploymentlog.docs-api.index-refresh-timeout-seconds:600}";

    private final SystemRepository systemRepository;
    private final DeploymentRepository deploymentRepository;
    private final DocsApiDtoFactory dtoFactory;
    private final DocsApiEtagSupport etagSupport;
    private final EntityManager entityManager;

    /**
     * @param stopRequested asked before each system; once true, the computation ends with {@link RefreshStopped} and
     *                      its transaction rolls back
     */
    @TransactionalReadReplica(timeoutString = REFRESH_TIMEOUT_SECONDS)
    @RetryOnDatabaseFailover
    public SystemIndexDto systemIndex(BooleanSupplier stopRequested) {
        return buildSystemIndex(stopRequested);
    }

    /**
     * @param stopRequested asked before each Jira project, as for {@link #systemIndex(BooleanSupplier)}
     */
    @TransactionalReadReplica(timeoutString = REFRESH_TIMEOUT_SECONDS)
    @RetryOnDatabaseFailover
    public JiraProjectIndexDto jiraProjectIndex(BooleanSupplier stopRequested) {
        return buildJiraProjectIndex(stopRequested);
    }

    /**
     * The one computation of the systems index, also for the requests computing it ({@link DocsApiReader}): a stored
     * and a computed index must be byte-identical. In the caller's transaction.
     * <p>
     * <b>One system at a time.</b> To list the tags of both resources of every system, the index builds them: the
     * current state and every version of every component with its deployments - in all, every code deployment on the
     * stages of the version flows. Loaded within one persistence context, they would all stay in memory until the
     * transaction ends. So each system is loaded on its own and the persistence context is cleared after it: the
     * computation holds one system's entities at a time, in the same transaction and with the same retry. As before,
     * each query reads what is committed when it runs (read committed), so the systems are read one after the other,
     * not as of one moment. The entries are sorted by name afterwards, as the systems were before.
     */
    public SystemIndexDto buildSystemIndex() {
        return buildSystemIndex(() -> false);
    }

    private SystemIndexDto buildSystemIndex(BooleanSupplier stopRequested) {
        List<SystemIndexEntryDto> entries = new ArrayList<>();
        for (UUID systemId : systemRepository.getAllSystemIds()) {
            stopIfRequested(stopRequested);
            systemRepository.findByIdWithAliases(systemId)
                    .ifPresent(system -> entries.add(dtoFactory.systemIndexEntry(system)));
            // Read-only: nothing to flush, only to forget
            entityManager.clear();
        }
        entries.sort(Comparator.comparing(SystemIndexEntryDto::name));
        return new SystemIndexDto(entries);
    }

    /**
     * The one computation of the Jira projects index, as {@link #buildSystemIndex()}. Computes every project's issues
     * resource, for its entity tag, one project at a time, as {@link DocsApiReader#readJiraProjectIssues} does for a
     * single project: the index costs as much as reading them all, but never holds more than one project's
     * deployments in memory at once, however many projects or deployments there are in total - the persistence
     * context is cleared after each project, as after each system in {@link #buildSystemIndex()}.
     */
    public JiraProjectIndexDto buildJiraProjectIndex() {
        return buildJiraProjectIndex(() -> false);
    }

    private JiraProjectIndexDto buildJiraProjectIndex(BooleanSupplier stopRequested) {
        List<JiraProjectIndexDto.JiraProjectEntryDto> entries = new ArrayList<>();
        for (String projectKey : distinctProjectKeys()) {
            stopIfRequested(stopRequested);
            entries.add(jiraProjectIndexEntry(projectKey));
            entityManager.clear();
        }
        return new JiraProjectIndexDto(entries);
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

    private static void stopIfRequested(BooleanSupplier stopRequested) {
        if (stopRequested.getAsBoolean()) {
            throw new RefreshStopped();
        }
    }

    private JiraProjectIndexDto.JiraProjectEntryDto jiraProjectIndexEntry(String projectKey) {
        JiraProjectIssuesDto project = dtoFactory.jiraProjects(
                        deploymentRepository.findAllDeploymentsWithJiraIssuesOfProject(projectKey), projectKey::equals)
                .get(projectKey);
        return new JiraProjectIndexDto.JiraProjectEntryDto(projectKey, project.issues().size(),
                etagSupport.entityTagOf(project), DocsApiPaths.jiraProjectIssuesPath(projectKey));
    }

    /**
     * A background refresh stopped before it was done, because the instance shuts down: not a failure. Not retried by
     * {@link RetryOnDatabaseFailover}, which retries only database failovers.
     */
    static final class RefreshStopped extends RuntimeException {
        RefreshStopped() {
            super("The docs API index refresh was stopped", null, false, false);
        }
    }
}
