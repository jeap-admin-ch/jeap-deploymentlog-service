package ch.admin.bit.jeap.deploymentlog.docgen.service;

import ch.admin.bit.jeap.db.tx.AwsJdbcFailoverExceptionClassifier;
import ch.admin.bit.jeap.deploymentlog.docgen.DocumentationGenerator;
import ch.admin.bit.jeap.deploymentlog.docgen.DocumentationTargetProperties;
import ch.admin.bit.jeap.deploymentlog.docgen.model.GeneratedDeploymentPageDto;
import ch.admin.bit.jeap.deploymentlog.domain.*;
import ch.admin.bit.jeap.deploymentlog.domain.System;
import jakarta.annotation.PostConstruct;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.task.TaskRejectedException;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.*;
import java.util.stream.Collectors;

import static net.logstash.logback.argument.StructuredArguments.value;

@Component
@Slf4j
public class DocgenAsyncService {

    private static final String SYSTEM_NAME = "systemName";
    private static final String COMPONENT_NAME = "componentName";
    public static final String DEPLOYMENT_ID = "deploymentId";
    private static final String PROJECT_KEY = "projectKey";
    private static final String JIRA_CHANGE_VIEW_TASK_KEY_PREFIX = "jira-change-view:";

    private static final int HISTORY_LOCK_RETRIES = 3;
    @Value("${jeap.deploymentlog.documentation-generator.history-lock-retry-delay:PT30S}")
    private Duration historyLockRetryDelay = Duration.ofSeconds(30);

    private final DocumentationGenerator documentationGenerator;
    private final DeploymentRepository deploymentRepository;
    private final DeploymentService deploymentService;
    private final DataRetentionRepository dataRetentionRepository;
    private final Counter errorCounter;
    private final DocgenLocks locks;
    private final DocgenTaskDispatcher dispatcher;
    private final DocumentationTargetProperties targets;

    public DocgenAsyncService(DocumentationGenerator documentationGenerator, DeploymentRepository deploymentRepository,
                              DataRetentionRepository dataRetentionRepository, MeterRegistry meterRegistry,
                              DocgenLocks locks, DocgenTaskDispatcher dispatcher, DeploymentService deploymentService,
                              DocumentationTargetProperties targets) {
        this.targets = targets;
        this.documentationGenerator = documentationGenerator;
        this.deploymentRepository = deploymentRepository;
        this.deploymentService = deploymentService;
        this.dataRetentionRepository = dataRetentionRepository;
        this.locks = locks;
        this.dispatcher = dispatcher;
        this.errorCounter = meterRegistry.counter("deploymentlog.docgen.deploymentpages.error");
    }

    @PostConstruct
    void validateHistoryRetryDelay() {
        if (historyLockRetryDelay.isNegative()) {
            throw new IllegalArgumentException("history-lock-retry-delay must not be negative");
        }
    }

    public void triggerDocgenForUndeployment(String systemName, UUID deploymentId) {
        if (confluenceDisabled()) {
            return;
        }
        deploymentService.resumePageGeneration(deploymentId);
        dispatcher.submitLive(deploymentTaskKey(deploymentId),
                () -> triggerDeploymentPageGeneration(deploymentId, systemName));
    }

    public void triggerDocgenForDeployment(UUID deploymentId) {
        if (confluenceDisabled()) {
            return;
        }
        deploymentService.resumePageGeneration(deploymentId);
        dispatcher.submitLive(deploymentTaskKey(deploymentId),
                () -> triggerDeploymentPageGeneration(deploymentId, null));
    }

    public void triggerRepairDocgenForDeployment(UUID deploymentId) {
        if (confluenceDisabled()) {
            return;
        }
        dispatcher.submitRepair(deploymentTaskKey(deploymentId),
                () -> triggerDeploymentPageGeneration(deploymentId, null, true));
    }

    private void triggerDeploymentPageGeneration(UUID deploymentId, String knownSystemName) {
        triggerDeploymentPageGeneration(deploymentId, knownSystemName, false);
    }

    private void triggerDeploymentPageGeneration(UUID deploymentId, String knownSystemName, boolean repair) {
        String systemName = knownSystemName;
        String componentName = null;
        try {
            if (repair) {
                deploymentService.markPageGenerationAttempted(deploymentId);
            }
            if (systemName == null) {
                systemName = deploymentRepository.getSystemNameForDeployment(deploymentId);
            }
            componentName = deploymentRepository.getComponentNameForDeployment(deploymentId);
            String lockedSystemName = systemName;
            String loggedComponentName = componentName;
            locks.runIfLockAquiredBeforeTimeout(systemName, () -> {
                // Housekeeping uses the same system lock. Recheck after acquiring it, since a queued repair
                // may have become obsolete or suppressed while waiting for the worker or another instance.
                if (!repair || deploymentRepository.isPageGenerationRepairRequired(deploymentId)) {
                    generateDeploymentPages(deploymentId, lockedSystemName, loggedComponentName);
                }
            });
        } catch (Exception ex) {
            handleDeploymentPageGenerationFailure(deploymentId, systemName, componentName, ex,
                    "Failed to trigger page generation");
        }
    }

    public void triggerDocgenForSystem(String systemName, Integer year) {
        if (confluenceDisabled()) {
            return;
        }
        dispatcher.submitBackground("system:" + systemName.toLowerCase(Locale.ROOT) + ":" + year,
                () -> runLockedForSystem(systemName,
                        () -> documentationGenerator.generateAllPagesForSystem(systemName, year)));
    }

    public void triggerDocumentationStructureReconciliation() {
        if (confluenceDisabled()) {
            return;
        }
        dispatcher.submitBackground("documentation-structure", this::reconcileDocumentationStructure);
    }

    private void reconcileDocumentationStructure() {
        try {
            // DocumentationGenerator acquires the dedicated global structure lock. Acquiring it here as a
            // system lock as well would resolve to the same non-reentrant ShedLock name and block until timeout.
            documentationGenerator.reconcileDocumentationStructure();
        } catch (Exception ex) {
            errorCounter.increment();
            log.warn("Documentation structure reconciliation failed", ex);
        }
    }

    public void triggerGenerateJiraLinksForSystem(String systemName, ZonedDateTime from, ZonedDateTime to) {
        if (confluenceDisabled()) {
            return;
        }
        String taskKey = "jira-links:" + systemName.toLowerCase(Locale.ROOT) + ":" + from + ":" + to;
        dispatcher.submitBackground(taskKey, () -> runLockedForSystem(systemName, () ->
                documentationGenerator.generateJiraLinksForSystem(systemName, from, to)));
    }

    private void generateDeploymentPages(UUID deploymentId, String systemName, String componentName) {
        try {
            // Legacy repairs may have no token. Keep them eligible even if page tracking commits
            // before a later component/Jira step fails; never replace a concurrently submitted request.
            deploymentService.requestPageGenerationIfAbsent(deploymentId);
            UUID requestId = deploymentRepository.getPageGenerationRequestId(deploymentId).orElse(null);
            GeneratedDeploymentPageDto generatedPage = documentationGenerator.generateDeploymentPages(deploymentId);
            if (generatedPage == null) {
                return;
            }
            if (requestId != null) {
                // A request arriving while generation was running must remain pending for the next run.
                deploymentService.completePageGenerationRequest(deploymentId, requestId);
            }
            generatedPage.getJiraProjectKeys().forEach(this::triggerJiraChangeViewRefreshOrLeaveForRepair);
        } catch (Exception ex) {
            handleDeploymentPageGenerationFailure(deploymentId, systemName, componentName, ex,
                    "Failed to generate pages");
        }
    }

    private void handleDeploymentPageGenerationFailure(UUID deploymentId, String systemName, String componentName,
                                                       Exception ex, String failureMessage) {
        if (ex instanceof DocgenLockTimeoutException) {
            log.info("Page generation lock is busy for deployment {}, system {} and component {}; " +
                            "leaving the request pending for the repair job",
                    value(DEPLOYMENT_ID, deploymentId), value(SYSTEM_NAME, systemName),
                    value(COMPONENT_NAME, componentName));
            return;
        }
        if (AwsJdbcFailoverExceptionClassifier.isRetryable(ex)) {
            log.info("Database connection recovered while processing page generation for deployment {}, " +
                            "system {} and component {}; " +
                            "leaving the page-generation request pending for the repair job",
                    value(DEPLOYMENT_ID, deploymentId), value(SYSTEM_NAME, systemName),
                    value(COMPONENT_NAME, componentName));
            log.debug("Page generation interrupted by a recovered database connection", ex);
            return;
        }
        errorCounter.increment();
        log.warn("{} for deployment {}, system {} and component {}", failureMessage,
                value(DEPLOYMENT_ID, deploymentId), value(SYSTEM_NAME, systemName),
                value(COMPONENT_NAME, componentName), ex);
    }

    /**
     * Keyed per project: while a refresh of the project is queued, further requests of the same project are absorbed
     * by it, so a burst of deployments referencing the same issues results in few refreshes.
     */
    public void triggerJiraChangeViewRefresh(String projectKey) {
        if (confluenceDisabled()) {
            return;
        }
        dispatcher.submitBackground(JIRA_CHANGE_VIEW_TASK_KEY_PREFIX + projectKey,
                () -> refreshJiraChangeView(projectKey));
    }

    private void triggerJiraChangeViewRefreshOrLeaveForRepair(String projectKey) {
        try {
            triggerJiraChangeViewRefresh(projectKey);
        } catch (TaskRejectedException ex) {
            log.info("Docgen queue is full; leaving the Jira change view of project {} for the repair job",
                    value(PROJECT_KEY, projectKey));
        }
    }

    private void refreshJiraChangeView(String projectKey) {
        try {
            documentationGenerator.refreshJiraChangeView(projectKey);
        } catch (DocgenLockTimeoutException ex) {
            log.info("Jira change view lock is busy for project {}; leaving its requests pending for the repair job",
                    value(PROJECT_KEY, projectKey));
        } catch (Exception ex) {
            if (AwsJdbcFailoverExceptionClassifier.isRetryable(ex)) {
                log.info("Database connection recovered while refreshing the Jira change view of project {}; " +
                        "leaving its requests pending for the repair job", value(PROJECT_KEY, projectKey));
                log.debug("Jira change view refresh interrupted by a recovered database connection", ex);
                return;
            }
            errorCounter.increment();
            log.warn("Failed to refresh the Jira change view of project {}", value(PROJECT_KEY, projectKey), ex);
        }
    }

    public void triggerMigrationForSystem(System system) {
        if (confluenceDisabled()) {
            return;
        }
        dispatcher.submitBackground("migration:" + system.getId(), () ->
                runLockedForSystem(system.getName(), () -> migrateSystem(system)));
    }

    private void migrateSystem(System system) {
        try {
            documentationGenerator.migrateSystem(system);
        } catch (Exception ex) {
            errorCounter.increment();
            log.warn("Failed to generate pages for system {}", value(SYSTEM_NAME, system.getName()), ex);
        }
    }

    public void triggerMergeSystems(System system, System oldSystem) {
        if (confluenceDisabled()) {
            return;
        }
        dispatcher.submitBackground("merge:" + system.getId() + ":" + oldSystem.getId(), () ->
                runLockedForSystem(system.getName(), () -> mergeSystems(system, oldSystem)));
    }

    private void mergeSystems(System system, System oldSystem) {
        try {
            documentationGenerator.mergeSystems(system, oldSystem);
        } catch (Exception ex) {
            errorCounter.increment();
            log.warn("Failed to generate pages for system {}", value(SYSTEM_NAME, system.getName()), ex);
        }
    }

    /**
     * Runs one system of a batch, making sure that a failure - including one while acquiring or releasing the lock -
     * does not abort the systems that have not been processed yet.
     */
    private void runLockedForSystem(String systemName, Runnable task) {
        try {
            locks.runWithSystemLock(systemName, task);
        } catch (Exception ex) {
            errorCounter.increment();
            log.warn("Docgen failed for system {}", value(SYSTEM_NAME, systemName), ex);
        }
    }

    public void triggerUpdateDeploymentListPages(String systemName, Collection<SystemEnv> systemEnvs) {
        if (confluenceDisabled()) {
            return;
        }
        // Update deployment history page per system (docgen lock is held per system name to avoid race conditions when
        // generating confluence pages). One task per system, so that a system waiting for its lock does not hold up
        // the other systems of the same batch.
        List<SystemEnv> requestedEnvironments = List.copyOf(systemEnvs);
        String environmentKey = requestedEnvironments.stream()
                .map(systemEnv -> systemEnv.getSystemId() + ":" + systemEnv.getEnvId())
                .distinct().sorted().collect(Collectors.joining(","));
        String taskKey = "deployment-history:" + systemName.toLowerCase(Locale.ROOT) + ":" + environmentKey;
        dispatcher.submitBackground(taskKey, () -> updateHistoryWithRetry(taskKey, systemName, requestedEnvironments, 0));
    }

    private void updateHistoryWithRetry(String taskKey, String systemName, List<SystemEnv> environments, int retries) {
        try {
            locks.runWithSystemLock(systemName, () -> documentationGenerator.updateDeploymentHistoryPages(environments));
        } catch (DocgenLockTimeoutException ex) {
            if (retries < HISTORY_LOCK_RETRIES) {
                scheduleHistoryRetry(taskKey, systemName, environments, retries + 1);
            } else {
                errorCounter.increment();
                log.info("History refresh for system {} and environment IDs {} skipped after {} lock retries: {}. "
                                + "No further retry is queued. History may remain outdated until the next successful "
                                + "deployment-page generation (including repair) for the same system and environment, "
                                + "or an explicit history refresh",
                        value(SYSTEM_NAME, systemName),
                        value("environmentIds", environments.stream().map(SystemEnv::getEnvId).distinct().toList()),
                        retries, ex.getMessage());
            }
        } catch (Exception ex) {
            errorCounter.increment();
            log.warn("Docgen failed for system {}", value(SYSTEM_NAME, systemName), ex);
        }
    }

    private void scheduleHistoryRetry(String taskKey, String systemName, List<SystemEnv> environments, int retry) {
        try {
            dispatcher.submitBackgroundAfter(taskKey,
                    () -> updateHistoryWithRetry(taskKey, systemName, environments, retry), historyLockRetryDelay);
            log.info("History generation for system {} deferred after lock timeout (retry {}/{})",
                    value(SYSTEM_NAME, systemName), retry, HISTORY_LOCK_RETRIES);
        } catch (TaskRejectedException ex) {
            errorCounter.increment();
            log.warn("Unable to enqueue history retry for system {}", value(SYSTEM_NAME, systemName), ex);
        }
    }

    public void triggerUpdatesAfterDataRetention(DataRetentionRefreshTask refreshTask) {
        if (confluenceDisabled()) {
            return;
        }
        dispatcher.submitBackground("retention-refresh:" + refreshTask.id(), () ->
                updatePagesAfterDataRetention(refreshTask));
    }

    private void updatePagesAfterDataRetention(DataRetentionRefreshTask refreshTask) {
        DataRetentionResult result = refreshTask.result();
        List<String> affectedSystemNames = result.systemEnvironments().stream()
                .map(SystemEnv::getSystemName)
                .distinct()
                .sorted()
                .toList();
        try {
            runLockedForSystems(affectedSystemNames, 0, () -> {
                if (documentationGenerator.updatePagesAfterDataRetentionIfStructureAvailable(result)) {
                    dataRetentionRepository.deletePendingRefreshTask(refreshTask.id());
                } else {
                    log.info("Documentation structure is busy; keeping data-retention refresh {} pending",
                            refreshTask.id());
                }
            });
        } catch (DocgenLockTimeoutException ex) {
            log.info("Documentation lock is busy; keeping data-retention refresh {} pending", refreshTask.id());
        } catch (Exception ex) {
            errorCounter.increment();
            log.warn("Docgen failed for data-retention refresh {}", refreshTask.id(), ex);
        }
    }

    private void runLockedForSystems(List<String> systemNames, int index, Runnable task) {
        if (index == systemNames.size()) {
            task.run();
            return;
        }
        locks.runWithSystemLock(systemNames.get(index), () -> runLockedForSystems(systemNames, index + 1, task));
    }

    /**
     * With Confluence publication off, no trigger generates pages or writes page tracking.
     */
    private boolean confluenceDisabled() {
        if (targets.isConfluenceEnabled()) {
            return false;
        }
        log.debug("Confluence publication is off; skipping the page generation");
        return true;
    }

    private static String deploymentTaskKey(UUID deploymentId) {
        return "deployment:" + deploymentId;
    }
}
