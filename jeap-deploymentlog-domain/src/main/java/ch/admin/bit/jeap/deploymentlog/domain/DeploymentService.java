package ch.admin.bit.jeap.deploymentlog.domain;

import ch.admin.bit.jeap.db.tx.TransactionalReadReplica;
import ch.admin.bit.jeap.db.tx.RetryOnDatabaseFailover;
import ch.admin.bit.jeap.deploymentlog.domain.exception.DeploymentNotFoundException;
import ch.admin.bit.jeap.deploymentlog.domain.exception.DeploymentPageNotFoundException;
import ch.admin.bit.jeap.deploymentlog.domain.exception.InvalidDeploymentStateForUpdateException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.time.Duration;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Stream;

import static java.util.stream.Collectors.toSet;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional
public class DeploymentService {

    private final DeploymentRepository deploymentRepository;
    private final DeploymentPageRepository deploymentPageRepository;
    private final SystemRepository systemRepository;
    private final EnvironmentRepository environmentRepository;
    private final SystemService systemService;
    private final ComponentRepository componentRepository;
    private final EnvironmentComponentVersionStateRepository environmentComponentVersionStateRepository;
    private final DeploymentStagingService deploymentStagingService;
    private final ApplicationEventPublisher eventPublisher;

    @RetryOnDatabaseFailover
    @SuppressWarnings("java:S107")
    public UUID createDeployment(String externalId,
                                 String versionName,
                                 ZonedDateTime taggedAt,
                                 String versionCtrlUrl,
                                 String commitRef,
                                 ZonedDateTime committedAt,
                                 boolean publishedVersion,
                                 String systemName,
                                 String componentName,
                                 String environmentName,
                                 String finalDeploymentEnvironmentName,
                                 DeploymentTarget target,
                                 ZonedDateTime startedAt,
                                 String startedBy,
                                 DeploymentUnit deploymentUnit,
                                 Set<Link> links,
                                 Map<String, String> properties,
                                 Set<String> referenceIdentifiers,
                                 String changelogComment,
                                 String changelogComparedToVersion,
                                 Set<String> changelogJiraIssueKeys,
                                 String remedyChangeId,
                                 Set<DeploymentType> deploymentTypes) {

        return createDeploymentWithFinalEnvironments(externalId,
                versionName,
                taggedAt,
                versionCtrlUrl,
                commitRef,
                committedAt,
                publishedVersion,
                systemName,
                componentName,
                environmentName,
                finalDeploymentEnvironmentName == null ? List.of() : List.of(finalDeploymentEnvironmentName),
                target,
                startedAt,
                startedBy,
                deploymentUnit,
                links,
                properties,
                referenceIdentifiers,
                changelogComment,
                changelogComparedToVersion,
                changelogJiraIssueKeys,
                remedyChangeId,
                deploymentTypes);
    }

    @RetryOnDatabaseFailover
    @SuppressWarnings("java:S107")
    public UUID createDeploymentWithFinalEnvironments(String externalId,
                                 String versionName,
                                 ZonedDateTime taggedAt,
                                 String versionCtrlUrl,
                                 String commitRef,
                                 ZonedDateTime committedAt,
                                 boolean publishedVersion,
                                 String systemName,
                                 String componentName,
                                 String environmentName,
                                 Collection<String> finalDeploymentEnvironmentNames,
                                 DeploymentTarget target,
                                 ZonedDateTime startedAt,
                                 String startedBy,
                                 DeploymentUnit deploymentUnit,
                                 Set<Link> links,
                                 Map<String, String> properties,
                                 Set<String> referenceIdentifiers,
                                 String changelogComment,
                                 String changelogComparedToVersion,
                                 Set<String> changelogJiraIssueKeys,
                                 String remedyChangeId,
                                 Set<DeploymentType> deploymentTypes) {

        return createOrReuseDeploymentWithFinalEnvironments(externalId,
                versionName,
                taggedAt,
                versionCtrlUrl,
                commitRef,
                committedAt,
                publishedVersion,
                systemName,
                componentName,
                environmentName,
                finalDeploymentEnvironmentNames,
                target,
                startedAt,
                startedBy,
                deploymentUnit,
                links,
                properties,
                referenceIdentifiers,
                changelogComment,
                changelogComparedToVersion,
                changelogJiraIssueKeys,
                remedyChangeId,
                deploymentTypes).deploymentId();
    }

    @RetryOnDatabaseFailover
    @SuppressWarnings("java:S107")
    public DeploymentCreationResult createOrReuseDeploymentWithFinalEnvironments(String externalId,
                                 String versionName,
                                 ZonedDateTime taggedAt,
                                 String versionCtrlUrl,
                                 String commitRef,
                                 ZonedDateTime committedAt,
                                 boolean publishedVersion,
                                 String systemName,
                                 String componentName,
                                 String environmentName,
                                 Collection<String> finalDeploymentEnvironmentNames,
                                 DeploymentTarget target,
                                 ZonedDateTime startedAt,
                                 String startedBy,
                                 DeploymentUnit deploymentUnit,
                                 Set<Link> links,
                                 Map<String, String> properties,
                                 Set<String> referenceIdentifiers,
                                 String changelogComment,
                                 String changelogComparedToVersion,
                                 Set<String> changelogJiraIssueKeys,
                                 String remedyChangeId,
                                 Set<DeploymentType> deploymentTypes) {

        Optional<Deployment> existingDeployment = deploymentRepository.findByExternalId(externalId);
        if (existingDeployment.isPresent()) {
            return new DeploymentCreationResult(existingDeployment.get().getId(), false);
        }

        final ch.admin.bit.jeap.deploymentlog.domain.Component component = systemService.retrieveOrCreateComponent(systemName, componentName);
        final Environment environment = retrieveOrCreateEnvironmentByName(environmentName);

        final ComponentVersion componentVersion = ComponentVersion.builder()
                .versionName(versionName)
                .taggedAt(taggedAt)
                .versionControlUrl(versionCtrlUrl)
                .commitRef(commitRef)
                .committedAt(committedAt)
                .publishedVersion(publishedVersion)
                .component(component)
                .deploymentUnit(deploymentUnit)
                .build();

        final Deployment deployment = Deployment.builder()
                .externalId(externalId)
                .startedAt(startedAt)
                .startedBy(startedBy)
                .environment(environment)
                .target(target)
                .componentVersion(componentVersion)
                .links(links)
                .changelog(createChangelog(changelogComment, changelogComparedToVersion, changelogJiraIssueKeys))
                .sequence(getDeploymentSequence(component, environment, versionName))
                .remedyChangeId(remedyChangeId)
                .properties(properties)
                .referenceIdentifiers(referenceIdentifiers)
                .deploymentTypes(deploymentTypes)
                .build();

        Deployment savedDeployment = deploymentRepository.save(deployment);
        deploymentStagingService.prepare(savedDeployment, finalDeploymentEnvironmentNames);
        eventPublisher.publishEvent(DeploymentStartedMetricEvent.from(savedDeployment));
        eventPublisher.publishEvent(DeploymentPayloadsChangedEvent.deployment(savedDeployment.getId()));
        eventPublisher.publishEvent(DeploymentRecordedEvent.started(savedDeployment.getId()));
        return new DeploymentCreationResult(savedDeployment.getId(), true);
    }

    @SuppressWarnings("java:S107")
    public Deployment createUndeployment(Deployment previousDeployment,
                                   String externalId,
                                   String systemName,
                                   String componentName,
                                   String environmentName,
                                   ZonedDateTime startedAt,
                                   String startedBy,
                                   String remedyChangeId) {

        final ch.admin.bit.jeap.deploymentlog.domain.Component component = systemService.retrieveOrCreateComponent(systemName, componentName);
        final Environment environment = retrieveOrCreateEnvironmentByName(environmentName);

        final ComponentVersion componentVersion = ComponentVersion.builder()
                .versionName("(undeployed)")
                .taggedAt(previousDeployment.getComponentVersion().getTaggedAt())
                .versionControlUrl(previousDeployment.getComponentVersion().getVersionControlUrl())
                .commitRef(previousDeployment.getComponentVersion().getCommitRef())
                .committedAt(previousDeployment.getComponentVersion().getCommittedAt())
                .publishedVersion(previousDeployment.getComponentVersion().isPublishedVersion())
                .component(component)
                .deploymentUnit(previousDeployment.getComponentVersion().getDeploymentUnit())
                .build();

        final Deployment deployment = Deployment.builder()
                .externalId(externalId)
                .startedAt(startedAt)
                .startedBy(startedBy)
                .environment(environment)
                .target(previousDeployment.getTarget())
                .componentVersion(componentVersion)
                .sequence(DeploymentSequence.UNDEPLOYED)
                .remedyChangeId(remedyChangeId)
                .build();

        Deployment savedUndeployment = deploymentRepository.save(deployment);
        eventPublisher.publishEvent(DeploymentPayloadsChangedEvent.deployment(savedUndeployment.getId()));
        eventPublisher.publishEvent(DeploymentRecordedEvent.undeploymentStarted(savedUndeployment.getId()));
        return savedUndeployment;
    }

    private DeploymentSequence getDeploymentSequence(ch.admin.bit.jeap.deploymentlog.domain.Component component, Environment environment, String versionName) {
        // A tombstoned state is not a live deployment to compare against: a redeploy after an undeploy is a
        // first deployment on this environment again, not a new version of one that is still running.
        final Optional<EnvironmentComponentVersionState> currentDeploymentState = environmentComponentVersionStateRepository.findByEnvironmentAndComponent(environment, component)
                .filter(state -> !state.isUndeployed());
        if (currentDeploymentState.isEmpty()) {
            return DeploymentSequence.FIRST;
        }
        else {
            if (currentDeploymentState.get().getComponentVersion().getVersionName().equals(versionName)) {
                return DeploymentSequence.REPEATED;
            }
        }
        return DeploymentSequence.NEW;
    }

    private Changelog createChangelog(String changelogComment, String changelogComparedToVersion, Set<String> changelogJiraIssueKeys) {
        if (changelogComment != null || changelogJiraIssueKeys != null) {
            Set<String> normalizedJiraIssueKeys = changelogJiraIssueKeys == null ? Set.of() :
                    changelogJiraIssueKeys.stream()
                            .filter(Objects::nonNull)
                            .map(String::trim)
                            .map(key -> key.toUpperCase(Locale.ROOT))
                            .collect(toSet());
            return Changelog.builder()
                    .comment(changelogComment)
                    .jiraIssueKeys(normalizedJiraIssueKeys)
                    .comparedToVersion(changelogComparedToVersion)
                    .build();
        }
        return null;
    }

    @RetryOnDatabaseFailover
    public UUID updateState(String externalId, DeploymentState state, String stateMessage, ZonedDateTime endedAt, Map<String, String> properties) throws DeploymentNotFoundException, InvalidDeploymentStateForUpdateException {
        final Deployment deployment = deploymentRepository.findByExternalIdForUpdate(externalId)
                .orElseThrow(() -> new DeploymentNotFoundException(externalId));
        boolean firstTerminalProcessing = deployment.getState() == DeploymentState.STARTED;

        deployment.getProperties().putAll(properties);

        switch (state) {
            case SUCCESS -> {
                deployment.success(endedAt, stateMessage);
                if (deployment.getSequence() != DeploymentSequence.UNDEPLOYED) {
                    updateEnvironmentComponentVersionState(deployment);
                }
            }
            case FAILURE -> deployment.failed(endedAt, stateMessage);
            case CANCELLED -> deployment.cancelled(endedAt, stateMessage);
            default -> throw new InvalidDeploymentStateForUpdateException(state);
        }

        if (firstTerminalProcessing) {
            DeploymentTerminalMetricEvent metricEvent = DeploymentTerminalMetricEvent.from(deployment);
            eventPublisher.publishEvent(metricEvent);
        }

        deployment.resumePageGeneration();
        eventPublisher.publishEvent(DeploymentPayloadsChangedEvent.deployment(deployment.getId()));
        if (firstTerminalProcessing) {
            // A repeated state update of a finished deployment is no new event for the Doc Service
            eventPublisher.publishEvent(DeploymentRecordedEvent.finished(deployment.getId(), deployment.getState()));
        }
        return deployment.getId();
    }

    /**
     * Whether the deployment is recorded, read on the primary: a pipeline may ask right after recording it, before
     * the read replica holds it.
     */
    @Transactional(readOnly = true)
    public boolean isRecorded(String externalId) {
        return deploymentRepository.findByExternalId(externalId).isPresent();
    }

    @TransactionalReadReplica
    public Optional<Deployment> findByExternalId(String externalId) {
        log.debug("Find the deployment with externalId '{}'", externalId);
        return deploymentRepository.findByExternalId(externalId);
    }

    @TransactionalReadReplica
    public Deployment getDeployment(String externalId) throws DeploymentNotFoundException {
        log.debug("Retrieve the deployment with externalId '{}'", externalId);
        return retrieveDeploymentByExternalId(externalId);
    }

    @TransactionalReadReplica
    public Page<Deployment> searchDeployments(DeploymentSearchCriteria criteria, Pageable pageable) {
        return deploymentRepository.search(criteria, pageable);
    }

    @TransactionalReadReplica
    public DeploymentPage getDeploymentPage(String externalId) throws DeploymentNotFoundException, DeploymentPageNotFoundException {
        log.debug("Retrieve the deployment page for the deployment with externalId '{}'", externalId);
        return deploymentPageRepository.findDeploymentPageByDeploymentId(retrieveDeploymentByExternalId(externalId).getId()).orElseThrow(() -> new DeploymentPageNotFoundException(externalId));
    }

    private Deployment retrieveDeploymentByExternalId(String externalId) throws DeploymentNotFoundException {
        return deploymentRepository.findByExternalId(externalId).orElseThrow(() -> new DeploymentNotFoundException(externalId));
    }

    private Environment retrieveOrCreateEnvironmentByName(String name) {
        return environmentRepository.findByName(name).orElseGet(() -> environmentRepository.save(new Environment(name)));
    }

    void updateEnvironmentComponentVersionState(Deployment deployment) {
        Set<DeploymentType> deploymentTypes = deployment.getDeploymentTypes();
        if (deploymentTypes == null || deploymentTypes.isEmpty() || deploymentTypes.contains(DeploymentType.CODE)) {
            // Different deployment rows may update the same snapshot. Serialize even its first creation.
            componentRepository.lockById(deployment.getComponentVersion().getComponent().getId());
            final Optional<EnvironmentComponentVersionState> snapshot = environmentComponentVersionStateRepository.findByEnvironmentAndComponent(deployment.getEnvironment(), deployment.getComponentVersion().getComponent());

            if (snapshot.isPresent()) {
                log.info("Updating current EnvironmentComponentVersionState {} with new version '{}' and deployment '{}'", snapshot.get(), deployment.getComponentVersion().getVersionName(), deployment.getEndedAt().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME));
                snapshot.get().updateVersion(deployment.getComponentVersion(), deployment);
            } else {
                final EnvironmentComponentVersionState envSaved = environmentComponentVersionStateRepository.save(EnvironmentComponentVersionState.fromDeployment(deployment));
                log.info("Created new EnvironmentComponentVersionState {}", envSaved);
            }
        } else {
            log.info("Skipping update of EnvironmentComponentVersionState for deployment with externalId '{}' as it is not a CODE deployment type", deployment.getExternalId());
        }
    }

    @TransactionalReadReplica
    public List<UUID> getMissingDeploymentPages(int limit, long minAgeMinutes, long maxAgeMinutes) {
        ZonedDateTime from = ZonedDateTime.now(ZoneId.systemDefault()).minusMinutes(maxAgeMinutes);
        ZonedDateTime to = ZonedDateTime.now(ZoneId.systemDefault()).minusMinutes(minAgeMinutes);
        return deploymentRepository.getDeploymentIdsWithMissingOrOutdatedGeneratedPages(limit, from, to);
    }

    public List<UUID> getMissingDeploymentPages(int limit, long minAgeMinutes) {
        ZonedDateTime to = ZonedDateTime.now(ZoneId.systemDefault()).minusMinutes(minAgeMinutes);
        return deploymentRepository.getDeploymentIdsWithMissingOrOutdatedGeneratedPages(limit, to);
    }

    public void markPageGenerationAttempted(UUID deploymentId) {
        deploymentRepository.markPageGenerationAttempted(List.of(deploymentId), ZonedDateTime.now(ZoneId.systemDefault()));
    }

    @TransactionalReadReplica
    public long countMissingDeploymentPages(int maxAgeDays) {
        ZonedDateTime from = ZonedDateTime.now(ZoneId.systemDefault()).minusDays(maxAgeDays);
        return deploymentRepository.countDeploymentsWithMissingOrOutdatedGeneratedPages(from);
    }

    @TransactionalReadReplica
    public List<DeploymentPage> getOutdatedNonProductiveDeploymentPages(Duration minAge, int keepAtLeastPageCount) {
        ZonedDateTime to = ZonedDateTime.now(ZoneId.systemDefault()).minus(minAge);
        return systemRepository.getAllSystemIds().stream()
                .flatMap(systemId -> getOutdatedNonProductiveDeploymentPagesForSystem(systemId, keepAtLeastPageCount, to))
                .toList();
    }

    public void suppressPageGeneration(DeploymentPage deploymentPage) {
        deploymentRepository.suppressPageGeneration(deploymentPage.getDeploymentId(),
                deploymentPage.getDeploymentStateTimestamp());
        deploymentPageRepository.delete(deploymentPage);
    }

    public void resumePageGeneration(UUID deploymentId) {
        deploymentRepository.resumePageGeneration(deploymentId);
    }

    public void requestPageGenerationIfAbsent(UUID deploymentId) {
        deploymentRepository.requestPageGenerationIfAbsent(deploymentId);
    }

    public void completePageGenerationRequest(UUID deploymentId, UUID requestId) {
        deploymentRepository.completePageGenerationRequest(deploymentId, requestId);
    }

    public int releaseLegacyPageGeneration(int limit, long minAgeMinutes, long maxAgeMinutes) {
        ZonedDateTime now = ZonedDateTime.now(ZoneId.systemDefault());
        return deploymentRepository.releaseLegacyPageGeneration(
                limit, now.minusMinutes(maxAgeMinutes), now.minusMinutes(minAgeMinutes));
    }

    private Stream<DeploymentPage> getOutdatedNonProductiveDeploymentPagesForSystem(UUID systemId, int keepAtLeastPageCount, ZonedDateTime to) {
        List<Environment> envs = environmentRepository.findNonProductiveEnvironmentsForSystemId(systemId);
        return envs.stream()
                .flatMap(env -> getOutdatedPagesForEnvironment(systemId, keepAtLeastPageCount, to, env));
    }

    private Stream<DeploymentPage> getOutdatedPagesForEnvironment(UUID systemId, int keepAtLeastPageCount, ZonedDateTime to, Environment env) {
        List<DeploymentPage> deploymentPages = deploymentPageRepository.getSystemDeploymentPagesForEnvironments(systemId, List.of(env));

        return deploymentPages.stream()
                .skip(keepAtLeastPageCount)
                .filter(page -> page.getDeploymentStateTimestamp().isBefore(to))
                .filter(this::canDeleteDeploymentPage);
    }

    boolean canDeleteDeploymentPage(DeploymentPage page) {
        // A deployment page for a component is only deleted if
        // - It is not the last successful deployment of the component
        // - It is not the last deployment of the component, regardless of state (i.e. if there is no successful deployment yet)
        // - It is not a deployment of the component that is newer than the last successful deployment

        Optional<Deployment> deploymentOptional = deploymentRepository.findById(page.getDeploymentId());
        if (deploymentOptional.isEmpty()) {
            // Deployment doesn't event exist - delete page
            return true;
        }
        Deployment deployment = deploymentOptional.get();

        return !pageShowsLastSuccessfulDeploymentOrNewer(page, deployment) &&
                !pageShowsNewestDeployment(page, deployment);
    }

    private boolean pageShowsLastSuccessfulDeploymentOrNewer(DeploymentPage page, Deployment deployment) {
        Optional<Deployment> lastSuccess = deploymentRepository.getLastSuccessfulDeploymentForComponent(
                deployment.getComponentVersion().getComponent(),
                deployment.getEnvironment());
        if (lastSuccess.isEmpty()) {
            return false;
        }
        Deployment lastSuccessfulDeployment = lastSuccess.get();

        boolean pageIsForLastSuccess = lastSuccessfulDeployment.getId().equals(page.getDeploymentId());
        boolean pageIsForDeploymentNewerThanLastSuccess = deployment.getStartedAt().isAfter(lastSuccessfulDeployment.getStartedAt());

        return pageIsForLastSuccess || pageIsForDeploymentNewerThanLastSuccess;
    }

    private boolean pageShowsNewestDeployment(DeploymentPage page, Deployment deployment) {
        Optional<Deployment> lastDeployment = deploymentRepository.getLastDeploymentForComponent(
                deployment.getComponentVersion().getComponent(),
                deployment.getEnvironment());
        // There is a last deployment for the component, and this is the page for it - keep it
        return lastDeployment.isPresent() && lastDeployment.get().getId().equals(page.getDeploymentId());
    }

    @TransactionalReadReplica
    public Set<SystemEnv> getSystemAndEnvsForDeploymentIds(Set<UUID> deploymentIds) {
        return deploymentIds.stream()
                .map(deploymentRepository::getById)
                .map(SystemEnv::from)
                .collect(toSet());
    }

    @TransactionalReadReplica
    public Deployment getLastDeploymentForComponent(ch.admin.bit.jeap.deploymentlog.domain.Component component, Environment env) {
        return deploymentRepository.getLastDeploymentForComponent(component, env)
                .orElseThrow(() -> new IllegalStateException(String.format("Last deployment not found for component '%s' in environment '%s'", component.getName(), env.getName())));
    }

}
