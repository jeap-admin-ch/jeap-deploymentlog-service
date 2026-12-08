package ch.admin.bit.jeap.deploymentlog.domain;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/**
 * Interface to be implemented by a persistence provider to access @{@link Deployment}s
 */
public interface DeploymentRepository {

    boolean isPageGenerationRepairRequired(UUID deploymentId);

    Optional<UUID> getPageGenerationRequestId(UUID deploymentId);

    void requestPageGenerationIfAbsent(UUID deploymentId);

    void completePageGenerationRequest(UUID deploymentId, UUID requestId);

    void resumePageGeneration(UUID deploymentId);

    void suppressPageGeneration(UUID deploymentId, ZonedDateTime pageStateTimestamp);

    int releaseLegacyPageGeneration(int limit, ZonedDateTime from, ZonedDateTime to);

    Deployment save(Deployment deployment);

    Optional<Deployment> findByExternalId(String externalId);

    /**
     * Every deployment started in {@code [from, to)}, by start, then external ID - the deployments of a docs API day.
     */
    List<Deployment> findStartedBetween(ZonedDateTime from, ZonedDateTime to);

    /**
     * @return the IDs of the deployments whose deployment unit has these coordinates
     */
    List<UUID> findIdsByDeploymentUnitCoordinates(String coordinates);

    /**
     * @return the IDs of the deployments carrying this reference identifier
     */
    List<UUID> findIdsByReferenceIdentifier(String referenceIdentifier);

    /**
     * @return the IDs of the deployments of the system's components
     */
    List<UUID> findIdsBySystemId(UUID systemId);

    Optional<Deployment> findByExternalIdForUpdate(String externalId);

    Page<Deployment> search(DeploymentSearchCriteria criteria, Pageable pageable);

    List<Deployment> findAllDeploymentForSystemAndEnv(System system, Environment environment);

    List<Deployment> findAllDeploymentsForSystemStartedBetween(System system, ZonedDateTime from, ZonedDateTime to);

    List<Integer> findAllDeploymentsYearsForSystemAndEnv(System system, Environment environment);

    List<Deployment> findDeploymentForSystemAndEnvLimited(System system, Environment environment, int maxShow);

    List<Deployment> findDeploymentForEnvLimited(Environment environment, ZonedDateTime minStartedAt, int limit);

    Deployment getById(UUID deploymentId);

    Optional<Deployment> findById(UUID deploymentId);

    /**
     * @return the deployments that still exist, in no particular order
     */
    List<Deployment> findAllById(Collection<UUID> deploymentIds);

    List<UUID> getDeploymentIdsWithMissingOrOutdatedGeneratedPages(int limit, ZonedDateTime from, ZonedDateTime to);

    default List<UUID> getDeploymentIdsWithMissingOrOutdatedGeneratedPages(int limit, ZonedDateTime to) {
        return getDeploymentIdsWithMissingOrOutdatedGeneratedPages(
                limit, ZonedDateTime.ofInstant(Instant.EPOCH, ZoneOffset.UTC), to);
    }

    void markPageGenerationAttempted(List<UUID> deploymentIds, ZonedDateTime attemptedAt);

    long countDeploymentsWithMissingOrOutdatedGeneratedPages(ZonedDateTime from);

    List<DeploymentMetricIdentity> findDeploymentMetricIdentities();

    List<DeploymentMetricIdentity> findStartedDeploymentMetricIdentities();

    void recordTerminalDeploymentMetric(DeploymentTerminalMetricEvent event);

    void reconcileTerminalDeploymentMetrics();

    List<DeploymentMetricValue> findDeploymentMetricValues();

    Optional<Deployment> getLastDeploymentForComponent(Component component, Environment env);

    Optional<Deployment> getLastSuccessfulDeploymentForComponent(Component component, Environment env);

    Optional<Deployment> getLastSuccessfulCodeDeploymentForComponentDifferentToVersion(Component component, Environment env, String version);

    String getSystemNameForDeployment(UUID deploymentId);

    String getComponentNameForDeployment(UUID deploymentId);

    Optional<Deployment> getLastDeploymentForBusinessVersion(Component component,
                                                              Environment environment,
                                                              String versionName,
                                                              UUID excludedDeploymentId);

    boolean hasSuccessfulDeploymentForBusinessVersion(Component component,
                                                       Environment environment,
                                                       String versionName,
                                                       UUID excludedDeploymentId);

    boolean existsCodeDeploymentForComponent(UUID componentId);

    List<Deployment> findDeploymentsWithJiraIssuesStartedAtOrAfter(ZonedDateTime startedAt);

    /**
     * Narrows the search to issue keys starting with {@code <projectKey>-}. The project key may contain
     * {@code _}, a wildcard in this match, so callers must still filter the issue keys by project.
     */
    List<Deployment> findDeploymentsWithJiraIssuesOfProjectStartedAtOrAfter(String projectKey, ZonedDateTime startedAt);

    /**
     * Every distinct Jira issue key a changelog names, regardless of when the deployment started: cheap input to
     * derive the distinct project keys without loading the deployments themselves.
     */
    List<String> findDistinctJiraIssueKeys();

    /**
     * Every deployment whose changelog names an issue key starting with {@code <projectKey>-}, regardless of when it
     * started. As for {@link #findDeploymentsWithJiraIssuesOfProjectStartedAtOrAfter}, callers must still filter the
     * issue keys by project.
     */
    List<Deployment> findAllDeploymentsWithJiraIssuesOfProject(String projectKey);

    List<Deployment> findCodeDeploymentsForJiraIssues(Set<String> normalizedIssueKeys);

    List<Deployment> findDeploymentsForJiraIssues(Set<String> normalizedIssueKeys);
}
