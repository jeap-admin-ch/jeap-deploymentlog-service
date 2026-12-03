package ch.admin.bit.jeap.deploymentlog.mcp.tools;

import ch.admin.bit.jeap.deploymentlog.domain.*;
import ch.admin.bit.jeap.deploymentlog.domain.System;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class DeploymentHistoryQueriesTest {

    private final NameResolver names = mock(NameResolver.class);
    private final DeploymentService deploymentService = mock(DeploymentService.class);
    private final DeploymentHistoryQueries queries = new DeploymentHistoryQueries(names, deploymentService,
            new SourceProvider("deploymentlog-test", Clock.fixed(Instant.parse("2026-11-30T10:15:30Z"), ZoneOffset.UTC)));

    private final System system = new System("jme");
    private final Component service = new Component("service", system);
    private final ZonedDateTime from = ZonedDateTime.parse("2026-09-01T00:00:00+02:00");

    @Test
    void searchesWithTheStoredNames_newestFirst_andTheRequestedOffset() {
        when(names.environment("dev")).thenReturn(new Environment("DEV"));
        when(names.system("JME-ALIAS")).thenReturn(system);
        when(names.component(system, "service")).thenReturn(service);
        when(deploymentService.searchDeployments(any(), any())).thenReturn(new PageImpl<>(List.of()));

        ResultPage<FoundDeployment, DeploymentFilters> page = queries.findDeployments(new DeploymentFilters("JME-ALIAS",
                "service", "dev", "1.2.3", "JEAP-1", from, null, DeploymentState.SUCCESS), 30, 15);

        assertThat(page.filters()).as("echoed with the stored names")
                .isEqualTo(new DeploymentFilters("jme", "service", "DEV", "1.2.3", "JEAP-1", from, null, DeploymentState.SUCCESS));

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(deploymentService).searchDeployments(eq(new DeploymentSearchCriteria(from, null, "DEV", "jme", "service",
                "1.2.3", null, "JEAP-1", DeploymentState.SUCCESS)), pageable.capture());
        assertThat(pageable.getValue().getOffset()).isEqualTo(30);
        assertThat(pageable.getValue().getPageSize()).isEqualTo(15);
        assertThat(pageable.getValue().getSort())
                .isEqualTo(Sort.by(Sort.Order.desc("startedAt"), Sort.Order.asc("externalId")));
    }

    @Test
    void componentWithoutSystem_isSearchedInAllSystems() {
        when(names.componentName("service")).thenReturn("service");
        when(deploymentService.searchDeployments(any(), any())).thenReturn(new PageImpl<>(List.of()));

        queries.findDeployments(new DeploymentFilters(null, "service", null, null, null, null, null, null), 0, 20);

        verify(deploymentService).searchDeployments(eq(new DeploymentSearchCriteria(null, null, null, null, "service",
                null, null, null, null)), any());
        verify(names, never()).component(any());
    }

    @Test
    void returnsAPage_withTheTotalOfTheSearch() {
        Deployment deployment = Deployment.builder()
                .externalId("d1").startedAt(from).startedBy("pipeline").environment(new Environment("DEV"))
                .target(new DeploymentTarget("cf", "http://localhost/cf", "details"))
                .componentVersion(ComponentVersion.builder().versionName("1.0.0").committedAt(from)
                        .versionControlUrl("https://git.example").commitRef("abc").publishedVersion(false)
                        .component(service)
                        .deploymentUnit(DeploymentUnit.builder().artifactRepositoryUrl("http://url")
                                .coordinates("org:service:1.0.0").type(DeploymentUnitType.DOCKER_IMAGE).build())
                        .build())
                .sequence(DeploymentSequence.NEW)
                .build();
        when(names.system("jme")).thenReturn(system);
        when(deploymentService.searchDeployments(any(), any()))
                .thenReturn(new PageImpl<>(List.of(deployment), new OffsetLimitPageRequest(5, 1), 7));

        ResultPage<FoundDeployment, DeploymentFilters> page = queries.findDeployments(
                new DeploymentFilters("jme", null, null, null, null, null, null, null), 5, 1);

        assertThat(page.items()).extracting(FoundDeployment::deploymentId).containsExactly("d1");
        assertThat(page.items()).extracting(FoundDeployment::systemName, FoundDeployment::componentName,
                        FoundDeployment::environment, FoundDeployment::version)
                .as("the filtered system is left out, the other fields are kept")
                .containsExactly(tuple(null, "service", "DEV", "1.0.0"));
        assertThat(page.total()).isEqualTo(7);
        assertThat(page.nextOffset()).isEqualTo(6);
        assertThat(page.source().name()).isEqualTo("deploymentlog-test");
    }
}
