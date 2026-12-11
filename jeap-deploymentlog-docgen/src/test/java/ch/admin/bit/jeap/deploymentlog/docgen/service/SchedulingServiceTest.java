package ch.admin.bit.jeap.deploymentlog.docgen.service;

import ch.admin.bit.jeap.deploymentlog.docgen.DocumentationTargetProperties;

import ch.admin.bit.jeap.deploymentlog.docgen.ConfluenceAdapter;
import ch.admin.bit.jeap.deploymentlog.domain.ComponentPageCleanupCandidate;
import ch.admin.bit.jeap.deploymentlog.domain.ComponentPageRepository;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentPage;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentPageRepository;
import ch.admin.bit.jeap.deploymentlog.domain.VersionDeploymentRepository;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentService;
import ch.admin.bit.jeap.deploymentlog.domain.JiraChangeViewRequestRepository;
import ch.admin.bit.jeap.deploymentlog.domain.EnvironmentComponentVersionStateRepository;
import ch.admin.bit.jeap.deploymentlog.domain.DataRetentionRepository;
import ch.admin.bit.jeap.deploymentlog.domain.DataRetentionCandidate;
import ch.admin.bit.jeap.deploymentlog.domain.DataRetentionRefreshTask;
import ch.admin.bit.jeap.deploymentlog.domain.DataRetentionResult;
import ch.admin.bit.jeap.deploymentlog.domain.SystemEnv;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import net.javacrumbs.shedlock.core.LockAssert;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.InOrder;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.task.TaskRejectedException;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.UUID;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.inOrder;

@ExtendWith(MockitoExtension.class)
class SchedulingServiceTest {

    private final DocumentationTargetProperties targets = new DocumentationTargetProperties();

    @Mock
    private DeploymentService deploymentServiceMock;
    @Mock
    private DocgenAsyncService docgenAsyncServiceMock;
    @Mock
    private ConfluenceAdapter confluenceAdapter;
    @Mock
    private MeterRegistry meterRegistryMock;
    @Mock
    private DeploymentPageRepository deploymentPageRepository;
    @Mock
    private DataRetentionRepository dataRetentionRepository;
    @Mock
    private ComponentPageRepository componentPageRepository;
    @Mock
    private VersionDeploymentRepository versionDeploymentRepository;
    @Mock
    private EnvironmentComponentVersionStateRepository environmentComponentVersionStateRepository;
    @Mock
    private DocgenLocks docgenLocksMock;
    @Mock
    private JiraChangeViewRequestRepository jiraChangeViewRequestRepository;

    @BeforeEach
    void runTasksProtectedByDocgenLocks() {
        org.mockito.Mockito.lenient().doAnswer(invocation -> {
            invocation.getArgument(1, Runnable.class).run();
            return null;
        }).when(docgenLocksMock).runIfLockAquiredBeforeTimeout(any(), any());
    }

    @Test
    void generateMissingPages() {
        LockAssert.TestHelper.makeAllAssertsPass(true);
        SchedulingConfigProperties props = new SchedulingConfigProperties();
        SchedulingService schedulingService = new SchedulingService(
                deploymentServiceMock, docgenAsyncServiceMock, confluenceAdapter, deploymentPageRepository, props,
                new HousekeepingConfigProperties(), dataRetentionRepository, componentPageRepository,
                versionDeploymentRepository, environmentComponentVersionStateRepository, docgenLocksMock, meterRegistryMock,
                jiraChangeViewRequestRepository, targets);
        UUID outdatedDeploymentId = UUID.randomUUID();
        when(deploymentServiceMock.getMissingDeploymentPages(50, 5, 10_080))
                .thenReturn(List.of(outdatedDeploymentId));

        schedulingService.generateMissingPages();

        verify(deploymentServiceMock).releaseLegacyPageGeneration(50, 5, 10_080);
        verify(deploymentServiceMock).getMissingDeploymentPages(50, 5, 10_080);
        verify(docgenAsyncServiceMock).triggerRepairDocgenForDeployment(outdatedDeploymentId);
    }

    @Test
    void generateMissingPages_resubmitsPendingJiraChangeViewRefreshesOldestFirst() {
        LockAssert.TestHelper.makeAllAssertsPass(true);
        SchedulingService schedulingService = schedulingService(new HousekeepingConfigProperties());
        when(jiraChangeViewRequestRepository.findProjectKeysRequestedBefore(any(), eq(50)))
                .thenReturn(List.of("OLDEST", "OLDER"));

        schedulingService.generateMissingPages();

        var order = inOrder(docgenAsyncServiceMock);
        order.verify(docgenAsyncServiceMock).triggerJiraChangeViewRefresh("OLDEST");
        order.verify(docgenAsyncServiceMock).triggerJiraChangeViewRefresh("OLDER");
    }

    @Test
    void generateMissingPages_repairsJiraChangeViewEvenWhenTheQueueIsFull() {
        LockAssert.TestHelper.makeAllAssertsPass(true);
        SchedulingService schedulingService = schedulingService(new HousekeepingConfigProperties());
        UUID deploymentId = UUID.randomUUID();
        when(deploymentServiceMock.getMissingDeploymentPages(50, 5, 10_080)).thenReturn(List.of(deploymentId));
        doThrow(new TaskRejectedException("queue full"))
                .when(docgenAsyncServiceMock).triggerRepairDocgenForDeployment(deploymentId);
        when(jiraChangeViewRequestRepository.findProjectKeysRequestedBefore(any(), eq(50)))
                .thenReturn(List.of("FIRST", "SECOND"));
        doThrow(new TaskRejectedException("queue full"))
                .when(docgenAsyncServiceMock).triggerJiraChangeViewRefresh("FIRST");

        schedulingService.generateMissingPages();

        verify(docgenAsyncServiceMock).triggerJiraChangeViewRefresh("FIRST");
        verify(docgenAsyncServiceMock, never()).triggerJiraChangeViewRefresh("SECOND");
    }

    @Test
    void generateMissingPages_checksForBoundedLegacyBatchOnEveryRun() {
        LockAssert.TestHelper.makeAllAssertsPass(true);
        SchedulingConfigProperties props = new SchedulingConfigProperties();
        SchedulingService schedulingService = new SchedulingService(
                deploymentServiceMock, docgenAsyncServiceMock, confluenceAdapter, deploymentPageRepository, props,
                new HousekeepingConfigProperties(), dataRetentionRepository, componentPageRepository,
                versionDeploymentRepository, environmentComponentVersionStateRepository, docgenLocksMock, meterRegistryMock,
                jiraChangeViewRequestRepository, targets);
        when(deploymentServiceMock.releaseLegacyPageGeneration(50, 5, 10_080))
                .thenReturn(50, 1, 0);
        when(deploymentServiceMock.getMissingDeploymentPages(50, 5, 10_080)).thenReturn(List.of());

        schedulingService.generateMissingPages();
        schedulingService.generateMissingPages();
        schedulingService.generateMissingPages();

        verify(deploymentServiceMock, times(3)).releaseLegacyPageGeneration(50, 5, 10_080);
    }

    @Test
    void generateMissingPages_usesConfiguredAgeWindow() {
        LockAssert.TestHelper.makeAllAssertsPass(true);
        SchedulingConfigProperties props = new SchedulingConfigProperties();
        props.setMaxAgeMinutes(2_880);
        SchedulingService schedulingService = new SchedulingService(
                deploymentServiceMock, docgenAsyncServiceMock, confluenceAdapter, deploymentPageRepository, props,
                new HousekeepingConfigProperties(), dataRetentionRepository, componentPageRepository,
                versionDeploymentRepository, environmentComponentVersionStateRepository, docgenLocksMock, meterRegistryMock,
                jiraChangeViewRequestRepository, targets);
        when(deploymentServiceMock.getMissingDeploymentPages(50, 5, 2_880)).thenReturn(List.of());

        schedulingService.generateMissingPages();

        verify(deploymentServiceMock).getMissingDeploymentPages(50, 5, 2_880);
    }

    @Test
    void generateMissingPages_leavesRemainingPagesForNextRunWhenQueueIsFull() {
        LockAssert.TestHelper.makeAllAssertsPass(true);
        SchedulingConfigProperties props = new SchedulingConfigProperties();
        SchedulingService schedulingService = new SchedulingService(
                deploymentServiceMock, docgenAsyncServiceMock, confluenceAdapter, deploymentPageRepository, props,
                new HousekeepingConfigProperties(), dataRetentionRepository, componentPageRepository,
                versionDeploymentRepository, environmentComponentVersionStateRepository, docgenLocksMock, meterRegistryMock,
                jiraChangeViewRequestRepository, targets);
        UUID firstDeploymentId = UUID.randomUUID();
        UUID secondDeploymentId = UUID.randomUUID();
        when(deploymentServiceMock.getMissingDeploymentPages(anyInt(), anyLong(), anyLong()))
                .thenReturn(List.of(firstDeploymentId, secondDeploymentId));
        org.mockito.Mockito.doThrow(new TaskRejectedException("queue full"))
                .when(docgenAsyncServiceMock).triggerRepairDocgenForDeployment(firstDeploymentId);

        schedulingService.generateMissingPages();

        verify(docgenAsyncServiceMock).triggerRepairDocgenForDeployment(firstDeploymentId);
        verify(docgenAsyncServiceMock, never()).triggerRepairDocgenForDeployment(secondDeploymentId);
    }

    @Test
    void outdatedPageHousekeeping() {
        LockAssert.TestHelper.makeAllAssertsPass(true);
        SchedulingConfigProperties props = new SchedulingConfigProperties();
        SchedulingService schedulingService = new SchedulingService(
                deploymentServiceMock, docgenAsyncServiceMock, confluenceAdapter, deploymentPageRepository, props,
                new HousekeepingConfigProperties(), dataRetentionRepository, componentPageRepository,
                versionDeploymentRepository, environmentComponentVersionStateRepository, docgenLocksMock, meterRegistryMock,
                jiraChangeViewRequestRepository, targets);
        String pageId = "123";
        DeploymentPage deploymentPage = DeploymentPage.builder()
                .id(UUID.randomUUID())
                .deploymentId(UUID.randomUUID())
                .pageId(pageId)
                .lastUpdatedAt(ZonedDateTime.now())
                .deploymentStateTimestamp(ZonedDateTime.now())
                .build();
        when(deploymentServiceMock.getOutdatedNonProductiveDeploymentPages(Duration.ofDays(7), 200))
                .thenReturn(List.of(deploymentPage));
        when(deploymentServiceMock.getSystemAndEnvsForDeploymentIds(Set.of(deploymentPage.getDeploymentId())))
                .thenReturn(Set.of(new SystemEnv(UUID.randomUUID(), "system", UUID.randomUUID())));

        schedulingService.outdatedPageHousekeeping();

        verify(confluenceAdapter).deletePage(pageId);
        verify(deploymentServiceMock).suppressPageGeneration(deploymentPage);
        verify(docgenLocksMock).runIfLockAquiredBeforeTimeout(eq("system"), any());
        verify(deploymentPageRepository, never()).delete(deploymentPage);
    }

    @Test
    void housekeepingRunsDataRetentionAndTriggersAffectedPageUpdates() {
        LockAssert.TestHelper.makeAllAssertsPass(true);
        SchedulingConfigProperties schedulingProps = new SchedulingConfigProperties();
        HousekeepingConfigProperties housekeepingProps = new HousekeepingConfigProperties();
        housekeepingProps.getConfluencePages().setEnabled(false);
        housekeepingProps.getDataRetention().setEnabled(true);
        housekeepingProps.getDataRetention().setDuration(Duration.ofDays(30));
        SchedulingService schedulingService = new SchedulingService(
                deploymentServiceMock, docgenAsyncServiceMock, confluenceAdapter, deploymentPageRepository,
                schedulingProps, housekeepingProps, dataRetentionRepository, componentPageRepository,
                versionDeploymentRepository, environmentComponentVersionStateRepository, docgenLocksMock, meterRegistryMock,
                jiraChangeViewRequestRepository, targets);
        UUID deploymentId = UUID.randomUUID();
        DataRetentionResult result = new DataRetentionResult(
                Set.of(new SystemEnv(UUID.randomUUID(), "system", UUID.randomUUID())),
                Set.of(UUID.randomUUID()), Set.of(UUID.randomUUID()), Set.of("JEAP-1"), 1,
                Set.of(deploymentId));
        when(dataRetentionRepository.findDeletionCandidates(any(), eq(500)))
                .thenReturn(List.of(new DataRetentionCandidate(deploymentId, "system")));
        when(dataRetentionRepository.deleteCandidates(eq(Set.of(deploymentId)), any())).thenReturn(result);
        DataRetentionRefreshTask refreshTask = DataRetentionRefreshTask.from(result);
        when(dataRetentionRepository.findPendingRefreshTasks(50)).thenReturn(List.of(refreshTask));

        schedulingService.housekeeping();

        verify(dataRetentionRepository).deleteCandidates(eq(Set.of(deploymentId)), any());
        verify(docgenAsyncServiceMock).triggerUpdatesAfterDataRetention(refreshTask);
    }

    @Test
    void housekeepingRetriesPendingRetentionRefreshWhenRetentionIsDisabled() {
        LockAssert.TestHelper.makeAllAssertsPass(true);
        HousekeepingConfigProperties housekeepingProps = new HousekeepingConfigProperties();
        housekeepingProps.getConfluencePages().setEnabled(false);
        DataRetentionRefreshTask refreshTask = DataRetentionRefreshTask.from(new DataRetentionResult(
                Set.of(new SystemEnv(UUID.randomUUID(), "system", UUID.randomUUID())),
                Set.of(), Set.of(), Set.of(), 1, Set.of(UUID.randomUUID())));
        when(dataRetentionRepository.findPendingRefreshTasks(50)).thenReturn(List.of(refreshTask));
        SchedulingService schedulingService = new SchedulingService(
                deploymentServiceMock, docgenAsyncServiceMock, confluenceAdapter, deploymentPageRepository,
                new SchedulingConfigProperties(), housekeepingProps, dataRetentionRepository,
                componentPageRepository, versionDeploymentRepository, environmentComponentVersionStateRepository, docgenLocksMock, meterRegistryMock,
                jiraChangeViewRequestRepository, targets);

        schedulingService.housekeeping();

        verify(docgenAsyncServiceMock).triggerUpdatesAfterDataRetention(refreshTask);
    }

    @Test
    void componentPageCleanupDeletesConfluenceBeforeConditionalTrackingAndUsesSystemLock() {
        LockAssert.TestHelper.makeAllAssertsPass(true);
        HousekeepingConfigProperties housekeepingProps = componentPageCleanupOnly();
        ComponentPageCleanupCandidate candidate = new ComponentPageCleanupCandidate(
                UUID.randomUUID(), "component-page", "system");
        when(componentPageRepository.findCleanupCandidates(100)).thenReturn(List.of(candidate));
        when(componentPageRepository.markCleanupAttemptedIfNoRelevantDeployment(eq(candidate.componentId()), any()))
                .thenReturn(1);
        when(versionDeploymentRepository.existsForComponent(candidate.componentId())).thenReturn(false);
        when(componentPageRepository.deleteIfNoRelevantDeployment(candidate.componentId())).thenReturn(1);
        SchedulingService schedulingService = schedulingService(housekeepingProps);

        schedulingService.housekeeping();

        InOrder deletionOrder = inOrder(componentPageRepository, docgenLocksMock, confluenceAdapter);
        deletionOrder.verify(componentPageRepository)
                .markCleanupAttemptedIfNoRelevantDeployment(eq(candidate.componentId()), any());
        deletionOrder.verify(docgenLocksMock).runIfLockAquiredBeforeTimeout(eq("system"), any());
        deletionOrder.verify(confluenceAdapter).deletePage("component-page");
        deletionOrder.verify(componentPageRepository).deleteIfNoRelevantDeployment(candidate.componentId());
    }

    @Test
    void failedComponentPageDeletionKeepsTrackingAndContinuesWithNextCandidate() {
        LockAssert.TestHelper.makeAllAssertsPass(true);
        HousekeepingConfigProperties housekeepingProps = componentPageCleanupOnly();
        ComponentPageCleanupCandidate failed = new ComponentPageCleanupCandidate(
                UUID.randomUUID(), "failed-page", "first-system");
        ComponentPageCleanupCandidate successful = new ComponentPageCleanupCandidate(
                UUID.randomUUID(), "successful-page", "second-system");
        when(componentPageRepository.findCleanupCandidates(100)).thenReturn(List.of(failed, successful));
        when(componentPageRepository.markCleanupAttemptedIfNoRelevantDeployment(any(), any())).thenReturn(1);
        when(componentPageRepository.deleteIfNoRelevantDeployment(successful.componentId())).thenReturn(1);
        org.mockito.Mockito.doThrow(new IllegalStateException("Confluence unavailable"))
                .when(confluenceAdapter).deletePage(failed.pageId());
        SchedulingService schedulingService = schedulingService(housekeepingProps);

        schedulingService.housekeeping();

        verify(componentPageRepository)
                .markCleanupAttemptedIfNoRelevantDeployment(eq(failed.componentId()), any());
        verify(componentPageRepository)
                .markCleanupAttemptedIfNoRelevantDeployment(eq(successful.componentId()), any());
        verify(componentPageRepository, never()).deleteIfNoRelevantDeployment(failed.componentId());
        verify(confluenceAdapter).deletePage(successful.pageId());
        verify(componentPageRepository).deleteIfNoRelevantDeployment(successful.componentId());
    }

    @Test
    void componentPageCleanupRechecksFlowBeforeDeleting() {
        LockAssert.TestHelper.makeAllAssertsPass(true);
        HousekeepingConfigProperties housekeepingProps = componentPageCleanupOnly();
        ComponentPageCleanupCandidate candidate = new ComponentPageCleanupCandidate(
                UUID.randomUUID(), "component-page", "system");
        when(componentPageRepository.findCleanupCandidates(100)).thenReturn(List.of(candidate));
        when(componentPageRepository.markCleanupAttemptedIfNoRelevantDeployment(eq(candidate.componentId()), any()))
                .thenReturn(1);
        when(versionDeploymentRepository.existsForComponent(candidate.componentId())).thenReturn(true);
        SchedulingService schedulingService = schedulingService(housekeepingProps);

        schedulingService.housekeeping();

        verify(versionDeploymentRepository).existsForComponent(candidate.componentId());
        verify(confluenceAdapter, never()).deletePage(candidate.pageId());
        verify(componentPageRepository, never()).deleteIfNoRelevantDeployment(candidate.componentId());
    }

    @Test
    void componentPageCleanupDoesNotWaitForLockWhenAtomicMarkFindsCandidateNoLongerObsolete() {
        LockAssert.TestHelper.makeAllAssertsPass(true);
        HousekeepingConfigProperties housekeepingProps = componentPageCleanupOnly();
        ComponentPageCleanupCandidate candidate = new ComponentPageCleanupCandidate(
                UUID.randomUUID(), "component-page", "system");
        when(componentPageRepository.findCleanupCandidates(100)).thenReturn(List.of(candidate));
        when(componentPageRepository.markCleanupAttemptedIfNoRelevantDeployment(eq(candidate.componentId()), any()))
                .thenReturn(0);
        SchedulingService schedulingService = schedulingService(housekeepingProps);

        schedulingService.housekeeping();

        verify(docgenLocksMock, never()).runIfLockAquiredBeforeTimeout(any(), any());
        verify(versionDeploymentRepository, never()).existsForComponent(any());
        verify(confluenceAdapter, never()).deletePage(any());
    }

    @Test
    void unavailableSystemLockStillLeavesCleanupAttemptMarkedForRotation() {
        LockAssert.TestHelper.makeAllAssertsPass(true);
        HousekeepingConfigProperties housekeepingProps = componentPageCleanupOnly();
        ComponentPageCleanupCandidate candidate = new ComponentPageCleanupCandidate(
                UUID.randomUUID(), "component-page", "system");
        when(componentPageRepository.findCleanupCandidates(100)).thenReturn(List.of(candidate));
        when(componentPageRepository.markCleanupAttemptedIfNoRelevantDeployment(eq(candidate.componentId()), any()))
                .thenReturn(1);
        org.mockito.Mockito.doNothing().when(docgenLocksMock).runIfLockAquiredBeforeTimeout(any(), any());
        SchedulingService schedulingService = schedulingService(housekeepingProps);

        schedulingService.housekeeping();

        verify(componentPageRepository)
                .markCleanupAttemptedIfNoRelevantDeployment(eq(candidate.componentId()), any());
        verify(docgenLocksMock).runIfLockAquiredBeforeTimeout(eq("system"), any());
        verify(versionDeploymentRepository, never()).existsForComponent(any());
        verify(confluenceAdapter, never()).deletePage(any());
        verify(componentPageRepository, never()).deleteIfNoRelevantDeployment(any());
    }

    @Test
    void componentPageCleanupAttemptsAtMostConfiguredBatchSize() {
        LockAssert.TestHelper.makeAllAssertsPass(true);
        HousekeepingConfigProperties housekeepingProps = componentPageCleanupOnly();
        housekeepingProps.getComponentPages().setBatchSize(2);
        ComponentPageCleanupCandidate first = new ComponentPageCleanupCandidate(
                UUID.randomUUID(), "first-page", "system");
        ComponentPageCleanupCandidate second = new ComponentPageCleanupCandidate(
                UUID.randomUUID(), "second-page", "system");
        when(componentPageRepository.findCleanupCandidates(2)).thenReturn(List.of(first, second));
        when(componentPageRepository.markCleanupAttemptedIfNoRelevantDeployment(any(), any())).thenReturn(0);
        SchedulingService schedulingService = schedulingService(housekeepingProps);

        schedulingService.housekeeping();

        verify(componentPageRepository).findCleanupCandidates(2);
        verify(componentPageRepository, times(2)).markCleanupAttemptedIfNoRelevantDeployment(any(), any());
    }

    @Test
    void componentPageCleanupRunsAfterDataRetention() {
        LockAssert.TestHelper.makeAllAssertsPass(true);
        HousekeepingConfigProperties housekeepingProps = componentPageCleanupOnly();
        housekeepingProps.getDataRetention().setEnabled(true);
        housekeepingProps.getDataRetention().setDuration(Duration.ofDays(30));
        SchedulingService schedulingService = schedulingService(housekeepingProps);

        schedulingService.housekeeping();

        InOrder housekeepingOrder = inOrder(dataRetentionRepository, componentPageRepository);
        housekeepingOrder.verify(dataRetentionRepository).findDeletionCandidates(any(), eq(500));
        housekeepingOrder.verify(componentPageRepository).findCleanupCandidates(100);
    }

    @Test
    void componentPageCleanupRunsWhenDataRetentionIsDisabled() {
        LockAssert.TestHelper.makeAllAssertsPass(true);
        HousekeepingConfigProperties housekeepingProps = componentPageCleanupOnly();
        SchedulingService schedulingService = schedulingService(housekeepingProps);

        schedulingService.housekeeping();

        verify(componentPageRepository).findCleanupCandidates(100);
        verify(dataRetentionRepository, never()).findDeletionCandidates(any(), anyInt());
    }

    @Test
    void failedConfluenceDeletionKeepsDeploymentData() {
        LockAssert.TestHelper.makeAllAssertsPass(true);
        HousekeepingConfigProperties housekeepingProps = new HousekeepingConfigProperties();
        housekeepingProps.getConfluencePages().setEnabled(false);
        housekeepingProps.getDataRetention().setEnabled(true);
        housekeepingProps.getDataRetention().setDuration(Duration.ofDays(30));
        SchedulingService schedulingService = new SchedulingService(
                deploymentServiceMock, docgenAsyncServiceMock, confluenceAdapter, deploymentPageRepository,
                new SchedulingConfigProperties(), housekeepingProps, dataRetentionRepository,
                componentPageRepository, versionDeploymentRepository, environmentComponentVersionStateRepository, docgenLocksMock, meterRegistryMock,
                jiraChangeViewRequestRepository, targets);
        UUID deploymentId = UUID.randomUUID();
        DeploymentPage deploymentPage = DeploymentPage.builder()
                .id(UUID.randomUUID()).deploymentId(deploymentId).pageId("page")
                .lastUpdatedAt(ZonedDateTime.now()).deploymentStateTimestamp(ZonedDateTime.now()).build();
        when(dataRetentionRepository.findDeletionCandidates(any(), eq(500)))
                .thenReturn(List.of(new DataRetentionCandidate(deploymentId, "system")));
        when(deploymentPageRepository.findDeploymentPagesByDeploymentIds(Set.of(deploymentId)))
                .thenReturn(List.of(deploymentPage));
        when(dataRetentionRepository.deleteCandidates(eq(Set.of()), any())).thenReturn(DataRetentionResult.empty());
        org.mockito.Mockito.doThrow(new IllegalStateException("Confluence unavailable"))
                .when(confluenceAdapter).deletePage("page");

        schedulingService.housekeeping();

        verify(dataRetentionRepository).deleteCandidates(eq(Set.of()), any());
    }

    @Test
    void failedPageDeletionDoesNotPreventDeletingOtherDeployments() {
        LockAssert.TestHelper.makeAllAssertsPass(true);
        HousekeepingConfigProperties housekeepingProps = new HousekeepingConfigProperties();
        housekeepingProps.getConfluencePages().setEnabled(false);
        housekeepingProps.getDataRetention().setEnabled(true);
        housekeepingProps.getDataRetention().setDuration(Duration.ofDays(30));
        SchedulingService schedulingService = new SchedulingService(
                deploymentServiceMock, docgenAsyncServiceMock, confluenceAdapter, deploymentPageRepository,
                new SchedulingConfigProperties(), housekeepingProps, dataRetentionRepository,
                componentPageRepository, versionDeploymentRepository, environmentComponentVersionStateRepository, docgenLocksMock, meterRegistryMock,
                jiraChangeViewRequestRepository, targets);
        UUID firstDeploymentId = UUID.randomUUID();
        UUID secondDeploymentId = UUID.randomUUID();
        DeploymentPage firstPage = deploymentPage(firstDeploymentId, "first-page");
        DeploymentPage secondPage = deploymentPage(secondDeploymentId, "second-page");
        when(dataRetentionRepository.findDeletionCandidates(any(), eq(500))).thenReturn(List.of(
                new DataRetentionCandidate(firstDeploymentId, "system"),
                new DataRetentionCandidate(secondDeploymentId, "system")));
        when(deploymentPageRepository.findDeploymentPagesByDeploymentIds(
                Set.of(firstDeploymentId, secondDeploymentId))).thenReturn(List.of(firstPage, secondPage));
        when(dataRetentionRepository.deleteCandidates(eq(Set.of(firstDeploymentId)), any()))
                .thenReturn(new DataRetentionResult(Set.of(), Set.of(), Set.of(), Set.of(), 1, Set.of(firstDeploymentId)));
        org.mockito.Mockito.doAnswer(invocation -> {
            if ("second-page".equals(invocation.getArgument(0))) {
                throw new IllegalStateException("Confluence unavailable");
            }
            return null;
        }).when(confluenceAdapter).deletePage(any());

        schedulingService.housekeeping();

        verify(deploymentPageRepository).delete(firstPage);
        verify(deploymentPageRepository, never()).delete(secondPage);
        verify(dataRetentionRepository).deleteCandidates(eq(Set.of(firstDeploymentId)), any());
        verify(docgenAsyncServiceMock, never()).triggerDocgenForDeployment(any());
    }

    @Test
    void failedDatabaseDeletionRegeneratesPagesDeletedBeforeRollback() {
        LockAssert.TestHelper.makeAllAssertsPass(true);
        HousekeepingConfigProperties housekeepingProps = new HousekeepingConfigProperties();
        housekeepingProps.getConfluencePages().setEnabled(false);
        housekeepingProps.getDataRetention().setEnabled(true);
        housekeepingProps.getDataRetention().setDuration(Duration.ofDays(30));
        SchedulingService schedulingService = new SchedulingService(
                deploymentServiceMock, docgenAsyncServiceMock, confluenceAdapter, deploymentPageRepository,
                new SchedulingConfigProperties(), housekeepingProps, dataRetentionRepository,
                componentPageRepository, versionDeploymentRepository, environmentComponentVersionStateRepository, docgenLocksMock, meterRegistryMock,
                jiraChangeViewRequestRepository, targets);
        UUID deploymentId = UUID.randomUUID();
        DeploymentPage page = deploymentPage(deploymentId, "page");
        when(dataRetentionRepository.findDeletionCandidates(any(), eq(500)))
                .thenReturn(List.of(new DataRetentionCandidate(deploymentId, "system")));
        when(deploymentPageRepository.findDeploymentPagesByDeploymentIds(Set.of(deploymentId)))
                .thenReturn(List.of(page));
        when(dataRetentionRepository.deleteCandidates(eq(Set.of(deploymentId)), any()))
                .thenThrow(new IllegalStateException("database unavailable"));

        schedulingService.housekeeping();

        verify(docgenAsyncServiceMock).triggerDocgenForDeployment(deploymentId);
    }

    @Test
    void unavailableSystemLockPreventsRetentionCleanup() {
        LockAssert.TestHelper.makeAllAssertsPass(true);
        HousekeepingConfigProperties housekeepingProps = new HousekeepingConfigProperties();
        housekeepingProps.getConfluencePages().setEnabled(false);
        housekeepingProps.getDataRetention().setEnabled(true);
        housekeepingProps.getDataRetention().setDuration(Duration.ofDays(30));
        SchedulingService schedulingService = new SchedulingService(
                deploymentServiceMock, docgenAsyncServiceMock, confluenceAdapter, deploymentPageRepository,
                new SchedulingConfigProperties(), housekeepingProps, dataRetentionRepository,
                componentPageRepository, versionDeploymentRepository, environmentComponentVersionStateRepository, docgenLocksMock, meterRegistryMock,
                jiraChangeViewRequestRepository, targets);
        UUID deploymentId = UUID.randomUUID();
        when(dataRetentionRepository.findDeletionCandidates(any(), eq(500)))
                .thenReturn(List.of(new DataRetentionCandidate(deploymentId, "system")));
        org.mockito.Mockito.doNothing().when(docgenLocksMock).runIfLockAquiredBeforeTimeout(any(), any());

        schedulingService.housekeeping();

        verify(docgenLocksMock).runIfLockAquiredBeforeTimeout(eq("system"), any());
        verify(dataRetentionRepository, never()).deleteCandidates(any(), any());
        org.mockito.Mockito.verifyNoInteractions(confluenceAdapter, deploymentPageRepository);
    }

    @Test
    void housekeepingDeletesTombstonesOlderThanTheRetention() {
        LockAssert.TestHelper.makeAllAssertsPass(true);
        HousekeepingConfigProperties housekeepingProps = componentPageCleanupOnly();
        housekeepingProps.getComponentPages().setEnabled(false);
        housekeepingProps.getUndeployedComponents().setRetentionDays(10);
        SchedulingService schedulingService = schedulingService(housekeepingProps);
        ArgumentCaptor<ZonedDateTime> cutoff = ArgumentCaptor.forClass(ZonedDateTime.class);

        schedulingService.housekeeping();

        verify(environmentComponentVersionStateRepository).deleteUndeployedBefore(cutoff.capture());
        assertThat(cutoff.getValue()).isBetween(
                ZonedDateTime.now().minusDays(10).minusMinutes(1), ZonedDateTime.now().minusDays(10));
    }

    @Test
    void housekeepingKeepsTombstonesWhenUndeployedComponentCleanupIsDisabled() {
        LockAssert.TestHelper.makeAllAssertsPass(true);
        HousekeepingConfigProperties housekeepingProps = componentPageCleanupOnly();
        housekeepingProps.getUndeployedComponents().setEnabled(false);
        SchedulingService schedulingService = schedulingService(housekeepingProps);

        schedulingService.housekeeping();

        verify(environmentComponentVersionStateRepository, never()).deleteUndeployedBefore(any());
    }

    @Test
    void confluenceOff_generatesNoMissingPages() {
        LockAssert.TestHelper.makeAllAssertsPass(true);
        targets.getConfluence().setEnabled(false);
        SchedulingService schedulingService = schedulingService(new HousekeepingConfigProperties());

        schedulingService.generateMissingPages();

        verifyNoInteractions(deploymentServiceMock, docgenAsyncServiceMock, confluenceAdapter,
                jiraChangeViewRequestRepository);
    }

    @Test
    void confluenceOff_housekeepingDeletesNoConfluencePagesAndKeepsDataRetention() {
        LockAssert.TestHelper.makeAllAssertsPass(true);
        targets.getConfluence().setEnabled(false);
        HousekeepingConfigProperties housekeepingProps = new HousekeepingConfigProperties();
        housekeepingProps.getDataRetention().setEnabled(true);
        housekeepingProps.getDataRetention().setDuration(Duration.ofDays(30));
        UUID deploymentId = UUID.randomUUID();
        DeploymentPage page = deploymentPage(deploymentId, "page");
        when(dataRetentionRepository.findDeletionCandidates(any(), eq(500)))
                .thenReturn(List.of(new DataRetentionCandidate(deploymentId, "system")));
        when(deploymentPageRepository.findDeploymentPagesByDeploymentIds(Set.of(deploymentId)))
                .thenReturn(List.of(page));
        when(dataRetentionRepository.deleteCandidates(eq(Set.of(deploymentId)), any()))
                .thenReturn(new DataRetentionResult(Set.of(new SystemEnv(UUID.randomUUID(), "system", UUID.randomUUID())),
                        Set.of(), Set.of(), Set.of(), 1, Set.of(deploymentId)));
        DataRetentionRefreshTask pending = DataRetentionRefreshTask.from(new DataRetentionResult(
                Set.of(new SystemEnv(UUID.randomUUID(), "system", UUID.randomUUID())),
                Set.of(), Set.of(), Set.of(), 1, Set.of(UUID.randomUUID())));
        when(dataRetentionRepository.findPendingRefreshTasks(50)).thenReturn(List.of(pending));

        schedulingService(housekeepingProps).housekeeping();

        // The deployment goes, with its tracking; its page stays in Confluence
        verify(dataRetentionRepository).deleteCandidates(eq(Set.of(deploymentId)), any());
        verify(deploymentPageRepository).delete(page);
        verifyNoInteractions(confluenceAdapter, docgenAsyncServiceMock, componentPageRepository);
        // No page to refresh: the pending refresh is discarded instead of piling up
        verify(dataRetentionRepository).deletePendingRefreshTask(pending.id());
        // Undeployed-component cleanup is database only and keeps running
        verify(environmentComponentVersionStateRepository).deleteUndeployedBefore(any());
    }

    @Test
    void confluenceOff_reportsNoPageGenerationLag() {
        targets.getConfluence().setEnabled(false);
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        SchedulingService schedulingService = new SchedulingService(
                deploymentServiceMock, docgenAsyncServiceMock, confluenceAdapter, deploymentPageRepository,
                new SchedulingConfigProperties(), new HousekeepingConfigProperties(), dataRetentionRepository,
                componentPageRepository, versionDeploymentRepository, environmentComponentVersionStateRepository,
                docgenLocksMock, registry, jiraChangeViewRequestRepository, targets);

        schedulingService.updateMetrics();

        assertThat(registry.get("deploymentlog.docgen.deploymentpages.lag").gauge().value()).isZero();
        assertThat(registry.get("deploymentlog.docgen.jirachangeview.lag").gauge().value()).isZero();
        verifyNoInteractions(deploymentServiceMock, jiraChangeViewRequestRepository);
    }

    @Test
    void confluenceOn_reportsThePageGenerationLag() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        when(deploymentServiceMock.countMissingDeploymentPages(7)).thenReturn(3L);
        SchedulingService schedulingService = new SchedulingService(
                deploymentServiceMock, docgenAsyncServiceMock, confluenceAdapter, deploymentPageRepository,
                new SchedulingConfigProperties(), new HousekeepingConfigProperties(), dataRetentionRepository,
                componentPageRepository, versionDeploymentRepository, environmentComponentVersionStateRepository,
                docgenLocksMock, registry, jiraChangeViewRequestRepository, targets);

        schedulingService.updateMetrics();

        assertThat(registry.get("deploymentlog.docgen.deploymentpages.lag").gauge().value()).isEqualTo(3.0);
    }

    @Test
    void bothManualHousekeepingEntryPointsAreShedLockProtected() throws NoSuchMethodException {
        assertThat(SchedulingService.class.getMethod("housekeeping").getAnnotation(SchedulerLock.class)).isNotNull();
        assertThat(SchedulingService.class.getMethod("outdatedPageHousekeeping")
                .getAnnotation(SchedulerLock.class)).isNotNull();
    }

    private static DeploymentPage deploymentPage(UUID deploymentId, String pageId) {
        return DeploymentPage.builder()
                .id(UUID.randomUUID()).deploymentId(deploymentId).pageId(pageId)
                .lastUpdatedAt(ZonedDateTime.now()).deploymentStateTimestamp(ZonedDateTime.now()).build();
    }

    private HousekeepingConfigProperties componentPageCleanupOnly() {
        HousekeepingConfigProperties properties = new HousekeepingConfigProperties();
        properties.getConfluencePages().setEnabled(false);
        return properties;
    }

    private SchedulingService schedulingService(HousekeepingConfigProperties housekeepingProperties) {
        return new SchedulingService(
                deploymentServiceMock, docgenAsyncServiceMock, confluenceAdapter, deploymentPageRepository,
                new SchedulingConfigProperties(), housekeepingProperties, dataRetentionRepository,
                componentPageRepository, versionDeploymentRepository, environmentComponentVersionStateRepository, docgenLocksMock, meterRegistryMock,
                jiraChangeViewRequestRepository, targets);
    }
}
