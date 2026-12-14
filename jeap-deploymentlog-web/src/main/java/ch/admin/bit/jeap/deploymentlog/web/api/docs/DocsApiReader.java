package ch.admin.bit.jeap.deploymentlog.web.api.docs;

import ch.admin.bit.jeap.db.tx.RetryOnDatabaseFailover;
import ch.admin.bit.jeap.db.tx.TransactionalReadReplica;
import ch.admin.bit.jeap.deploymentlog.docgen.JiraIssueKey;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentDigestRepository;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentRepository;
import ch.admin.bit.jeap.deploymentlog.domain.DocsIndexSnapshotRepository.IndexSnapshot;
import ch.admin.bit.jeap.deploymentlog.domain.DocsIndexSnapshotRepository;
import ch.admin.bit.jeap.deploymentlog.domain.Environment;
import ch.admin.bit.jeap.deploymentlog.domain.EnvironmentRepository;
import ch.admin.bit.jeap.deploymentlog.domain.StagingEnvironmentResolver;
import ch.admin.bit.jeap.deploymentlog.domain.StagingProperties;
import ch.admin.bit.jeap.deploymentlog.domain.SystemService;
import ch.admin.bit.jeap.deploymentlog.domain.exception.DeploymentNotFoundException;
import ch.admin.bit.jeap.deploymentlog.domain.exception.SystemNotFoundException;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.CurrentStateDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.DeploymentDayDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.DeploymentDayIndexDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.DeploymentPayloadDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.EnvironmentsDto.EnvironmentDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.EnvironmentsDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.JiraProjectIndexDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.JiraProjectIssuesDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.SystemIndexDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.VersionFlowsDto;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.StreamSupport;

/**
 * Reads what the docs API delivers.
 * <p>
 * Each read is one read-only transaction on the read replica, retried once after a database failover. The
 * annotations sit here, on the methods that open the transaction, since the retry only repeats a transaction it
 * started itself. The entities are mapped to the docs API's DTOs inside the transaction.
 */
@Component
@RequiredArgsConstructor
class DocsApiReader {

    // The indexes compute every resource they list; a read beyond this aborts instead of tying up the replica
    static final String READ_TIMEOUT_SECONDS = "${jeap.deploymentlog.docs-api.read-timeout-seconds:120}";

    private final EnvironmentRepository environmentRepository;
    private final StagingEnvironmentResolver stagingEnvironmentResolver;
    private final StagingProperties stagingProperties;
    private final SystemService systemService;
    private final DocsApiDtoFactory dtoFactory;
    private final DeploymentRepository deploymentRepository;
    private final DeploymentDigestRepository digestRepository;
    private final DeploymentDigests digests;
    private final DocsIndexSnapshotRepository indexSnapshotRepository;
    private final DocsApiIndexComputation indexComputation;

    @TransactionalReadReplica(timeoutString = READ_TIMEOUT_SECONDS)
    @RetryOnDatabaseFailover
    public EnvironmentsDto readEnvironments() {
        List<EnvironmentDto> environments = StreamSupport.stream(environmentRepository.findAll().spliterator(), false)
                .sorted(Comparator.comparingInt(Environment::getStagingOrder).thenComparing(Environment::getName))
                .map(environment -> new EnvironmentDto(environment.getName(), environment.getStagingOrder(),
                        environment.isDevelopment(), environment.isProductive()))
                .toList();
        if (!stagingProperties.isEnabled()) {
            return new EnvironmentsDto(environments, null, null);
        }
        return new EnvironmentsDto(environments,
                stagingEnvironmentResolver.resolveStartEnvironment().getName(),
                stagingEnvironmentResolver.resolveDefaultFinalDeploymentEnvironment().getName());
    }

    @TransactionalReadReplica(timeoutString = READ_TIMEOUT_SECONDS)
    @RetryOnDatabaseFailover
    public SystemIndexDto readSystemIndex() {
        return indexComputation.buildSystemIndex();
    }

    /**
     * @param systemName matched by its exact name, then by name ignoring case, then by alias
     * @throws ch.admin.bit.jeap.deploymentlog.domain.exception.AmbiguousSystemNameException if no system has exactly
     *                                                                                      this name and several have
     *                                                                                      it ignoring case
     */
    @TransactionalReadReplica(timeoutString = READ_TIMEOUT_SECONDS, rollbackFor = Exception.class)
    @RetryOnDatabaseFailover
    public CurrentStateDto readCurrentState(String systemName) throws SystemNotFoundException {
        return dtoFactory.currentState(systemService.retrieveSystemByName(systemName));
    }

    /**
     * @param systemName matched by its exact name, then by name ignoring case, then by alias
     * @throws ch.admin.bit.jeap.deploymentlog.domain.exception.AmbiguousSystemNameException if no system has exactly
     *                                                                                      this name and several have
     *                                                                                      it ignoring case
     */
    @TransactionalReadReplica(timeoutString = READ_TIMEOUT_SECONDS, rollbackFor = Exception.class)
    @RetryOnDatabaseFailover
    public VersionFlowsDto readVersionFlows(String systemName) throws SystemNotFoundException {
        return dtoFactory.versionFlows(systemService.retrieveSystemByName(systemName));
    }

    /**
     * @param from the first day to list, null for all
     */
    @TransactionalReadReplica(timeoutString = READ_TIMEOUT_SECONDS)
    @RetryOnDatabaseFailover
    public DeploymentDayIndexDto readDayIndex(LocalDate from) {
        return new DeploymentDayIndexDto(digestRepository.findDays(from).stream()
                .map(day -> new DeploymentDayIndexDto.DayDto(day.day(), day.deployments(), day.digest(),
                        DocsApiPaths.deploymentDayPath(day.day())))
                .toList());
    }

    /**
     * Reads the day live, with the entity tag over the tags of the deployments it delivers: the stored tag only serves
     * the day index, which may lag behind until the queue is processed.
     */
    @TransactionalReadReplica(timeoutString = READ_TIMEOUT_SECONDS, rollbackFor = Exception.class)
    @RetryOnDatabaseFailover
    public TaggedRead<DeploymentDayDto> readDay(LocalDate day) throws DeploymentDayNotFoundException {
        ZonedDateTime start = day.atStartOfDay(DocsApiTime.ZONE);
        ZonedDateTime end = day.plusDays(1).atStartOfDay(DocsApiTime.ZONE);
        List<DeploymentPayloadDto> deployments = digests.payloadsWithEtag(deploymentRepository.findStartedBetween(start, end));
        if (deployments.isEmpty()) {
            throw new DeploymentDayNotFoundException(day);
        }
        String etag = DeploymentDigests.dayEtag(deployments.stream().map(DeploymentPayloadDto::etag).toList());
        return new TaggedRead<>(etag, new DeploymentDayDto(day, deployments));
    }

    @TransactionalReadReplica(timeoutString = READ_TIMEOUT_SECONDS, rollbackFor = Exception.class)
    @RetryOnDatabaseFailover
    public DeploymentPayloadDto readDeployment(String externalId) throws DeploymentNotFoundException {
        return deploymentRepository.findByExternalId(externalId)
                .map(digests::payloadWithEtag)
                .orElseThrow(() -> new DeploymentNotFoundException(externalId));
    }

    /**
     * Computes the index per request, when the stored one cannot be served (see {@link DocsApiIndexes}).
     */
    @TransactionalReadReplica(timeoutString = READ_TIMEOUT_SECONDS)
    @RetryOnDatabaseFailover
    public JiraProjectIndexDto readJiraProjectIndex() {
        return indexComputation.buildJiraProjectIndex();
    }

    /**
     * @return the index the background refresh stored, if it did
     */
    @TransactionalReadReplica(timeoutString = READ_TIMEOUT_SECONDS)
    @RetryOnDatabaseFailover
    public Optional<IndexSnapshot> readIndexSnapshot(String index) {
        return indexSnapshotRepository.find(index);
    }

    /**
     * @param projectKey matched ignoring case
     */
    @TransactionalReadReplica(timeoutString = READ_TIMEOUT_SECONDS, rollbackFor = Exception.class)
    @RetryOnDatabaseFailover
    public JiraProjectIssuesDto readJiraProjectIssues(String projectKey) throws JiraProjectNotFoundException {
        String normalizedKey = projectKey.trim().toUpperCase(Locale.ROOT);
        // No query for what cannot be a project key
        if (!JiraIssueKey.isProjectKey(normalizedKey)) {
            throw new JiraProjectNotFoundException(normalizedKey);
        }
        JiraProjectIssuesDto project = dtoFactory.jiraProjects(
                deploymentRepository.findAllDeploymentsWithJiraIssuesOfProject(normalizedKey),
                normalizedKey::equals).get(normalizedKey);
        if (project == null) {
            throw new JiraProjectNotFoundException(normalizedKey);
        }
        return project;
    }

    /**
     * A resource whose entity tag is not the digest of its body.
     */
    record TaggedRead<T>(String etag, T body) {
    }
}
