package ch.admin.bit.jeap.deploymentlog.docgen.service;

import ch.admin.bit.jeap.deploymentlog.docgen.DocumentationGenerator;
import ch.admin.bit.jeap.deploymentlog.docgen.DocumentationTargetProperties;
import ch.admin.bit.jeap.deploymentlog.domain.DataRetentionRefreshTask;
import ch.admin.bit.jeap.deploymentlog.domain.DataRetentionRepository;
import ch.admin.bit.jeap.deploymentlog.domain.DataRetentionResult;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentRepository;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentService;
import ch.admin.bit.jeap.deploymentlog.domain.System;
import ch.admin.bit.jeap.deploymentlog.domain.SystemEnv;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * With Confluence publication off, no trigger generates a page or writes page tracking.
 */
@ExtendWith(MockitoExtension.class)
class DocgenAsyncServiceConfluenceDisabledTest {

    @Mock
    private DocumentationGenerator documentationGenerator;
    @Mock
    private DeploymentRepository deploymentRepository;
    @Mock
    private DeploymentService deploymentService;
    @Mock
    private DataRetentionRepository dataRetentionRepository;
    @Mock
    private DocgenLocks locks;

    private DocgenTaskDispatcher dispatcher;
    private DocgenAsyncService service;

    @BeforeEach
    void setUp() {
        DocumentationTargetProperties targets = new DocumentationTargetProperties();
        targets.getConfluence().setEnabled(false);
        dispatcher = new DocgenTaskDispatcher(10, 10);
        service = new DocgenAsyncService(documentationGenerator, deploymentRepository, dataRetentionRepository,
                new SimpleMeterRegistry(), locks, dispatcher, deploymentService, targets);
    }

    @AfterEach
    void tearDown() {
        dispatcher.shutdown();
    }

    @Test
    void noTriggerGeneratesPagesOrWritesPageTracking() {
        UUID deploymentId = UUID.randomUUID();
        System system = mock(System.class);
        System oldSystem = mock(System.class);
        SystemEnv systemEnv = new SystemEnv(UUID.randomUUID(), "system", UUID.randomUUID());

        service.triggerDocgenForDeployment(deploymentId);
        service.triggerDocgenForUndeployment("system", deploymentId);
        service.triggerRepairDocgenForDeployment(deploymentId);
        service.triggerDocgenForSystem("system", null);
        service.triggerDocumentationStructureReconciliation();
        service.triggerGenerateJiraLinksForSystem("system", ZonedDateTime.now().minusDays(1), ZonedDateTime.now());
        service.triggerJiraChangeViewRefresh("JEAP");
        service.triggerMigrationForSystem(system);
        service.triggerMergeSystems(system, oldSystem);
        service.triggerUpdateDeploymentListPages("system", List.of(systemEnv));
        service.triggerUpdatesAfterDataRetention(DataRetentionRefreshTask.from(new DataRetentionResult(
                Set.of(new SystemEnv(UUID.randomUUID(), "system", UUID.randomUUID())),
                Set.of(), Set.of(), Set.of(), 1, Set.of(UUID.randomUUID()))));

        assertThat(dispatcher.isIdle()).isTrue();
        verifyNoInteractions(documentationGenerator, deploymentRepository, deploymentService,
                dataRetentionRepository, locks, system, oldSystem);
    }
}
