package ch.admin.bit.jeap.deploymentlog.mcp.tools;

import ch.admin.bit.jeap.deploymentlog.domain.Component;
import ch.admin.bit.jeap.deploymentlog.domain.Environment;
import ch.admin.bit.jeap.deploymentlog.domain.EnvironmentComponentVersionStateRepository;
import ch.admin.bit.jeap.deploymentlog.domain.System;
import ch.admin.bit.jeap.mcp.McpToolException;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class DeploymentLogQueriesTest {

    private static final Instant NOW = Instant.parse("2026-11-30T10:15:30Z");

    private final NameResolver names = mock(NameResolver.class);
    private final EnvironmentComponentVersionStateRepository stateRepository = mock(EnvironmentComponentVersionStateRepository.class);
    private final SourceProvider sources = new SourceProvider("deploymentlog-test", Clock.fixed(NOW, ZoneOffset.UTC));
    private final DeploymentLogQueries queries = new DeploymentLogQueries(names, stateRepository, sources);

    private final Environment dev = new Environment("DEV");
    private final System system = new System("jme");
    private final Component service = new Component("service", system);

    @Test
    void getDeployedVersion_withSystem_resolvesTheComponentInThatSystem() {
        when(names.environment("dev")).thenReturn(dev);
        when(names.system("JME")).thenReturn(system);
        when(names.component(system, "service")).thenReturn(service);
        when(stateRepository.findByEnvironmentAndComponent(dev, service)).thenReturn(Optional.empty());

        DeployedVersion result = queries.getDeployedVersion("service", "dev", "JME");

        assertThat(result.status()).isEqualTo(DeploymentStatus.NOT_DEPLOYED);
        assertThat(result.environment()).as("the stored name").isEqualTo("DEV");
        assertThat(result.systemName()).isEqualTo("jme");
        assertThat(result.version()).isNull();
        assertThat(result.source()).isEqualTo(new Source("deploymentlog-test", NOW.atOffset(ZoneOffset.UTC)));
        verify(names, never()).component("service");
    }

    @Test
    void getDeployedVersion_withoutSystem_mapsTheCurrentStateOfTheUniqueComponent() {
        ZonedDateTime endedAt = ZonedDateTime.parse("2026-11-29T08:00:00+01:00");
        when(names.environment("DEV")).thenReturn(dev);
        when(names.component("service")).thenReturn(service);
        when(stateRepository.findByEnvironmentAndComponent(dev, service))
                .thenReturn(Optional.of(TestStates.deployed(service, dev, "2.0.0", "deployment-7", endedAt)));

        DeployedVersion result = queries.getDeployedVersion("service", "DEV", null);

        assertThat(result.status()).isEqualTo(DeploymentStatus.DEPLOYED);
        assertThat(result.version()).isEqualTo("2.0.0");
        assertThat(result.deployedAt()).isEqualTo(endedAt.toOffsetDateTime());
        assertThat(result.deploymentId()).isEqualTo("deployment-7");
    }

    @Test
    void nameErrors_arePassedOn() {
        when(names.environment("NOWHERE")).thenThrow(new McpToolException("ENVIRONMENT_NOT_FOUND", "msg"));

        assertThatThrownBy(() -> queries.getDeployedVersion("service", "NOWHERE", null))
                .isInstanceOfSatisfying(McpToolException.class, e -> assertThat(e.getCode()).isEqualTo("ENVIRONMENT_NOT_FOUND"));
        verifyNoInteractions(stateRepository);
    }

    @Test
    void getComponents_returnsAPage_withTheOffsetOfTheNextPage() {
        Component other = new Component("other", system);
        ZonedDateTime time = ZonedDateTime.parse("2026-11-29T08:00:00+01:00");
        when(names.system("jme")).thenReturn(system);
        when(stateRepository.countDeployedComponents(null, system, false)).thenReturn(5L);
        when(stateRepository.findDeployedComponents(null, system, false, 1, 2)).thenReturn(List.of(
                TestStates.deployed(other, dev, "1.0.0", "d1", time),
                TestStates.deployed(service, dev, "2.0.0", "d2", time)));

        ResultPage<DeployedComponent> page = queries.getComponents(null, "jme", false, 1, 2);

        assertThat(page.items()).extracting(DeployedComponent::componentName, DeployedComponent::version)
                .containsExactly(tuple("other", "1.0.0"), tuple("service", "2.0.0"));
        assertThat(page.total()).isEqualTo(5);
        assertThat(page.nextOffset()).isEqualTo(3);
        assertThat(page.source().name()).isEqualTo("deploymentlog-test");
        verify(names, never()).environment(any());
    }

    @Test
    void getComponents_filtersByEnvironment_includingUndeployedComponents() {
        when(names.environment("dev")).thenReturn(dev);
        when(stateRepository.countDeployedComponents(dev, null, true)).thenReturn(3L);
        when(stateRepository.findDeployedComponents(dev, null, true, 2, 2)).thenReturn(List.of(
                TestStates.undeployed(service, dev, "u1", ZonedDateTime.parse("2026-11-29T08:00:00+01:00"))));

        ResultPage<DeployedComponent> page = queries.getComponents("dev", null, true, 2, 2);

        assertThat(page.items()).extracting(DeployedComponent::status).containsExactly(DeploymentStatus.UNDEPLOYED);
        assertThat(page.nextOffset()).isNull();
    }

    @Test
    void getComponents_beyondTheLastEntry_doesNotQueryTheRows() {
        when(names.system("jme")).thenReturn(system);
        when(stateRepository.countDeployedComponents(null, system, true)).thenReturn(3L);

        ResultPage<DeployedComponent> page = queries.getComponents(null, "jme", true, 3, 10);

        assertThat(page.items()).isEmpty();
        assertThat(page.total()).isEqualTo(3);
        verify(stateRepository, never()).findDeployedComponents(any(), any(), anyBoolean(), anyLong(), anyInt());
    }
}
