package ch.admin.bit.jeap.deploymentlog.docgen.service;

import ch.admin.bit.jeap.deploymentlog.docgen.DocServiceLinks;
import ch.admin.bit.jeap.deploymentlog.docgen.DocServiceProperties;
import ch.admin.bit.jeap.deploymentlog.docgen.DocumentationTargetProperties;
import ch.admin.bit.jeap.deploymentlog.docgen.DocumentationTransactionRunner;
import ch.admin.bit.jeap.deploymentlog.docgen.JiraAdapter;
import ch.admin.bit.jeap.deploymentlog.domain.Changelog;
import ch.admin.bit.jeap.deploymentlog.domain.Deployment;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentRecordedEvent;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentRepository;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentState;
import ch.admin.bit.jeap.deploymentlog.domain.JiraIssueRemoteLinkRepository;
import ch.admin.bit.jeap.deploymentlog.domain.System;
import ch.admin.bit.jeap.deploymentlog.domain.SystemRepository;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class JiraRemoteLinkWriterTest {

    private static final String SITE_URL = "https://doc.example.com/site/deployments/";
    private static final String JEAP_1_URL = SITE_URL + "changes/jeap/jeap-1/";
    private static final String OTHER_2_URL = SITE_URL + "changes/other/other-2/";

    @Mock
    private JiraAdapter jiraAdapter;
    @Mock
    private JiraIssueRemoteLinkRepository remoteLinkRepository;
    @Mock
    private DeploymentRepository deploymentRepository;
    @Mock
    private SystemRepository systemRepository;
    @Mock
    private DocumentationTransactionRunner transactionRunner;

    private final DocumentationTargetProperties targets = new DocumentationTargetProperties();
    private DocgenTaskDispatcher dispatcher;
    private JiraRemoteLinkWriter writer;

    @BeforeEach
    void setUp() {
        targets.setLinksTarget(DocumentationTargetProperties.LinksTarget.DOC_SERVICE);
        DocServiceProperties docService = new DocServiceProperties();
        docService.setSiteUrl(SITE_URL);
        docService.setDetailsUrlPrefix(SITE_URL + "deployment/?id=");
        dispatcher = new DocgenTaskDispatcher(10, 10);
        when(transactionRunner.run(any())).thenAnswer(invocation -> ((Supplier<?>) invocation.getArgument(0)).get());
        when(jiraAdapter.updateIssueDocServiceRemoteLink(anyString(), anyString())).thenReturn(true);
        writer = new JiraRemoteLinkWriter(targets, new DocServiceLinks(docService), jiraAdapter, remoteLinkRepository,
                deploymentRepository, systemRepository, transactionRunner, dispatcher);
    }

    @AfterEach
    void tearDown() {
        dispatcher.shutdown();
    }

    @Test
    void writesTheLinksOfAStartedDeploymentAndRecordsThem() {
        UUID deploymentId = deploymentReferencing("JEAP-1", "other-2", "not a key");

        writer.onDeploymentRecorded(DeploymentRecordedEvent.started(deploymentId));
        awaitDispatcher();

        verify(jiraAdapter).updateIssueDocServiceRemoteLink("JEAP-1", JEAP_1_URL);
        verify(jiraAdapter).updateIssueDocServiceRemoteLink("OTHER-2", OTHER_2_URL);
        verify(remoteLinkRepository).recordWritten(eq("JEAP-1"), eq(JEAP_1_URL), any(ZonedDateTime.class));
        verify(remoteLinkRepository).recordWritten(eq("OTHER-2"), eq(OTHER_2_URL), any(ZonedDateTime.class));
        verifyNoMoreInteractions(jiraAdapter);
    }

    @Test
    void skipsAnIssueWhoseLinkAlreadyHasTheUrl() {
        UUID deploymentId = deploymentReferencing("JEAP-1");
        when(remoteLinkRepository.findWrittenUrl("JEAP-1")).thenReturn(Optional.of(JEAP_1_URL));

        writer.writeLinksOfDeployment(deploymentId);

        verifyNoInteractions(jiraAdapter);
        verify(remoteLinkRepository, never()).recordWritten(anyString(), anyString(), any());
    }

    @Test
    void rewritesALinkWhoseUrlChanged() {
        UUID deploymentId = deploymentReferencing("JEAP-1");
        when(remoteLinkRepository.findWrittenUrl("JEAP-1"))
                .thenReturn(Optional.of("https://doc.example.com/old-site/changes/jeap/jeap-1/"));

        writer.writeLinksOfDeployment(deploymentId);

        verify(jiraAdapter).updateIssueDocServiceRemoteLink("JEAP-1", JEAP_1_URL);
        verify(remoteLinkRepository).recordWritten(eq("JEAP-1"), eq(JEAP_1_URL), any(ZonedDateTime.class));
    }

    @Test
    void recordsNothingWhenJiraRefusesTheLink() {
        UUID deploymentId = deploymentReferencing("JEAP-1");
        when(jiraAdapter.updateIssueDocServiceRemoteLink(anyString(), anyString())).thenReturn(false);

        writer.writeLinksOfDeployment(deploymentId);

        verify(jiraAdapter).updateIssueDocServiceRemoteLink("JEAP-1", JEAP_1_URL);
        verify(remoteLinkRepository, never()).recordWritten(anyString(), anyString(), any());
    }

    @Test
    void oneFailingIssueDoesNotStopTheLinksOfTheOthers() {
        UUID deploymentId = deploymentReferencing("JEAP-2", "JEAP-1", "OTHER-2");
        when(remoteLinkRepository.findWrittenUrl("JEAP-2")).thenThrow(new IllegalStateException("database failover"));

        writer.writeLinksOfDeployment(deploymentId);

        verify(jiraAdapter).updateIssueDocServiceRemoteLink("JEAP-1", JEAP_1_URL);
        verify(jiraAdapter).updateIssueDocServiceRemoteLink("OTHER-2", OTHER_2_URL);
        verify(jiraAdapter, never()).updateIssueDocServiceRemoteLink(eq("JEAP-2"), anyString());
        verify(remoteLinkRepository).recordWritten(eq("JEAP-1"), eq(JEAP_1_URL), any(ZonedDateTime.class));
        verify(remoteLinkRepository).recordWritten(eq("OTHER-2"), eq(OTHER_2_URL), any(ZonedDateTime.class));
    }

    @Test
    void aFailingRecordDoesNotStopTheRepairOfTheOtherIssues() {
        System system = mock(System.class);
        ZonedDateTime from = ZonedDateTime.parse("2026-12-01T00:00:00+01:00[Europe/Zurich]");
        ZonedDateTime to = ZonedDateTime.parse("2026-12-10T00:00:00+01:00[Europe/Zurich]");
        when(systemRepository.findByNameIgnoreCase("orders")).thenReturn(Optional.of(system));
        Deployment deployment = deploymentWithIssues("JEAP-1", "OTHER-2");
        when(deploymentRepository.findAllDeploymentsForSystemStartedBetween(system, from, to))
                .thenReturn(List.of(deployment));
        // The repair writes in key order, so JEAP-1 fails first
        doThrow(new IllegalStateException("duplicate key")).when(remoteLinkRepository)
                .recordWritten(eq("JEAP-1"), anyString(), any());

        writer.repair("orders", from, to);

        verify(jiraAdapter).updateIssueDocServiceRemoteLink("OTHER-2", OTHER_2_URL);
        verify(remoteLinkRepository).recordWritten(eq("OTHER-2"), eq(OTHER_2_URL), any(ZonedDateTime.class));
    }

    @Test
    void writesNothingWhileTheLinksPointToConfluence() {
        targets.setLinksTarget(DocumentationTargetProperties.LinksTarget.CONFLUENCE);
        UUID deploymentId = deploymentReferencing("JEAP-1");

        writer.onDeploymentRecorded(DeploymentRecordedEvent.started(deploymentId));
        awaitDispatcher();

        verifyNoInteractions(jiraAdapter, deploymentRepository);
    }

    @Test
    void writesNothingForAFinalStateOrAnUndeployment() {
        UUID deploymentId = deploymentReferencing("JEAP-1");

        writer.onDeploymentRecorded(DeploymentRecordedEvent.finished(deploymentId, DeploymentState.SUCCESS));
        writer.onDeploymentRecorded(DeploymentRecordedEvent.undeploymentStarted(deploymentId));
        awaitDispatcher();

        verifyNoInteractions(jiraAdapter, deploymentRepository);
    }

    @Test
    void repairWritesTheLinksOfTheRangeRegardlessOfTheRecord() {
        System system = mock(System.class);
        ZonedDateTime from = ZonedDateTime.parse("2026-12-01T00:00:00+01:00[Europe/Zurich]");
        ZonedDateTime to = ZonedDateTime.parse("2026-12-10T00:00:00+01:00[Europe/Zurich]");
        when(systemRepository.findByNameIgnoreCase("orders")).thenReturn(Optional.of(system));
        Deployment first = deploymentWithIssues("JEAP-1");
        Deployment second = deploymentWithIssues("JEAP-1", "OTHER-2");
        when(deploymentRepository.findAllDeploymentsForSystemStartedBetween(system, from, to))
                .thenReturn(List.of(first, second));
        when(remoteLinkRepository.findWrittenUrl(anyString())).thenReturn(Optional.of(JEAP_1_URL));

        writer.repair("orders", from, to);

        verify(jiraAdapter).updateIssueDocServiceRemoteLink("JEAP-1", JEAP_1_URL);
        verify(jiraAdapter).updateIssueDocServiceRemoteLink("OTHER-2", OTHER_2_URL);
        verifyNoMoreInteractions(jiraAdapter);
        verify(remoteLinkRepository, never()).findWrittenUrl(anyString());
        verify(remoteLinkRepository).recordWritten(eq("JEAP-1"), eq(JEAP_1_URL), any(ZonedDateTime.class));
    }

    @Test
    void repairOfAnUnknownSystemWritesNothing() {
        writer.repair("unknown", ZonedDateTime.now().minusDays(1), ZonedDateTime.now());

        verifyNoInteractions(jiraAdapter);
    }

    private UUID deploymentReferencing(String... issueKeys) {
        UUID deploymentId = UUID.randomUUID();
        Deployment deployment = deploymentWithIssues(issueKeys);
        when(deploymentRepository.findById(deploymentId)).thenReturn(Optional.of(deployment));
        return deploymentId;
    }

    private static Deployment deploymentWithIssues(String... issueKeys) {
        Changelog changelog = mock(Changelog.class);
        // In the given order, so that a test can make the first issue fail
        when(changelog.getJiraIssueKeys()).thenReturn(new LinkedHashSet<>(List.of(issueKeys)));
        Deployment deployment = mock(Deployment.class);
        when(deployment.getChangelog()).thenReturn(changelog);
        return deployment;
    }

    private void awaitDispatcher() {
        Awaitility.await().atMost(Duration.ofSeconds(10)).until(dispatcher::isIdle);
    }
}
