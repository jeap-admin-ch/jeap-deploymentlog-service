package ch.admin.bit.jeap.deploymentlog.mcp.tools;

import ch.admin.bit.jeap.deploymentlog.domain.Component;
import ch.admin.bit.jeap.deploymentlog.domain.ComponentRepository;
import ch.admin.bit.jeap.deploymentlog.domain.Environment;
import ch.admin.bit.jeap.deploymentlog.domain.EnvironmentComponentVersionStateRepository;
import ch.admin.bit.jeap.deploymentlog.domain.EnvironmentRepository;
import ch.admin.bit.jeap.deploymentlog.domain.System;
import ch.admin.bit.jeap.deploymentlog.domain.SystemService;
import ch.admin.bit.jeap.deploymentlog.domain.exception.SystemNotFoundException;
import ch.admin.bit.jeap.mcp.McpToolException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class DeploymentLogQueriesTest {

    private final SystemService systemService = mock(SystemService.class);
    private final EnvironmentRepository environmentRepository = mock(EnvironmentRepository.class);
    private final ComponentRepository componentRepository = mock(ComponentRepository.class);
    private final EnvironmentComponentVersionStateRepository stateRepository = mock(EnvironmentComponentVersionStateRepository.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-11-30T10:15:30Z"), ZoneOffset.UTC);
    private final DeploymentLogQueries queries = new DeploymentLogQueries(systemService, environmentRepository,
            componentRepository, stateRepository, "deploymentlog-test", clock);

    private final Environment dev = environment("DEV", 0);
    private final Environment ref = environment("REF", 1);
    private final Environment prod = environment("PROD", Integer.MAX_VALUE);
    private final System system = new System("jme");
    private final Component service = new Component("service", system);

    @BeforeEach
    void setUp() throws SystemNotFoundException {
        when(environmentRepository.findAll()).thenReturn(List.of(prod, ref, dev));
        system.getComponents().add(service);
        when(systemService.retrieveSystemByName("jme")).thenReturn(system);
        when(systemService.retrieveSystemByName("unknown")).thenThrow(new SystemNotFoundException("unknown"));
        when(componentRepository.findByName("service")).thenReturn(List.of(service));
    }

    @Test
    void getDeployedVersion_reportsNotDeployed_withTheStoredNamesAndTheSource() throws SystemNotFoundException {
        // Name and alias resolution is up to SystemService; the result carries the stored name
        when(systemService.retrieveSystemByName("JME")).thenReturn(system);
        when(stateRepository.findByEnvironmentAndComponent(dev, service)).thenReturn(Optional.empty());

        DeployedVersion result = queries.getDeployedVersion("service", "dev", "JME");

        verify(systemService).retrieveSystemByName("JME");
        assertThat(result.status()).isEqualTo(DeploymentStatus.NOT_DEPLOYED);
        assertThat(result.environment()).isEqualTo("DEV");
        assertThat(result.systemName()).isEqualTo("jme");
        assertThat(result.version()).isNull();
        assertThat(result.source()).isEqualTo(new Source("deploymentlog-test", Instant.parse("2026-11-30T10:15:30Z").atOffset(ZoneOffset.UTC)));
    }

    @Test
    void getDeployedVersion_mapsTheCurrentStateOfTheComponent() {
        ZonedDateTime endedAt = ZonedDateTime.parse("2026-11-29T08:00:00+01:00");
        when(stateRepository.findByEnvironmentAndComponent(ref, service))
                .thenReturn(Optional.of(TestStates.deployed(service, ref, "2.0.0", "deployment-7", endedAt)));

        DeployedVersion result = queries.getDeployedVersion("service", "REF", null);

        assertThat(result.status()).isEqualTo(DeploymentStatus.DEPLOYED);
        assertThat(result.version()).isEqualTo("2.0.0");
        assertThat(result.deployedAt()).isEqualTo(endedAt.toOffsetDateTime());
        assertThat(result.deploymentId()).isEqualTo("deployment-7");
        assertThat(result.environment()).isEqualTo("REF");
    }

    @Test
    void environments_areMatchedExactlyFirst_thenCaseInsensitivelyIfUnambiguous() {
        Environment lowerCaseDev = environment("dev", 5);
        when(environmentRepository.findAll()).thenReturn(List.of(dev, lowerCaseDev, ref));

        queries.getDeployedVersion("service", "dev", null);
        verify(stateRepository).findByEnvironmentAndComponent(lowerCaseDev, service);

        assertError(() -> queries.getDeployedVersion("service", "Dev", null), "ENVIRONMENT_NOT_FOUND", "No environment named 'Dev'");
        queries.getDeployedVersion("service", "ref", null);
        verify(stateRepository).findByEnvironmentAndComponent(ref, service);
    }

    @Test
    void unknownEnvironment_listsTheKnownEnvironmentsInStagingOrder() {
        assertError(() -> queries.getDeployedVersion("service", "ABN", null), "ENVIRONMENT_NOT_FOUND",
                "Known environments: DEV, REF, PROD.");
    }

    @Test
    void unknownSystemAndComponent_areReportedWithHints() {
        assertError(() -> queries.getDeployedVersion("service", "DEV", "unknown"), "SYSTEM_NOT_FOUND", "'unknown'");
        assertError(() -> queries.getDeployedVersion("Service", "DEV", "jme"), "COMPONENT_NOT_FOUND",
                "System 'jme' has no component named 'Service' (component names are case-sensitive). Its components: service.");
        assertError(() -> queries.getDeployedVersion("other", "DEV", null), "COMPONENT_NOT_FOUND", "Pass systemName");
    }

    @Test
    void componentInSeveralSystems_isAmbiguousWithoutSystem() {
        when(componentRepository.findByName("service")).thenReturn(List.of(service, new Component("service", new System("abc"))));

        assertError(() -> queries.getDeployedVersion("service", "DEV", null), "AMBIGUOUS_COMPONENT", "several systems: abc, jme.");
    }

    @Test
    void getComponents_returnsAPage_withTheOffsetOfTheNextPage() {
        Component other = new Component("other", system);
        ZonedDateTime time = ZonedDateTime.parse("2026-11-29T08:00:00+01:00");
        when(stateRepository.countDeployedComponents(null, system, false)).thenReturn(5L);
        when(stateRepository.findDeployedComponents(null, system, false, 1, 2)).thenReturn(List.of(
                TestStates.deployed(other, dev, "1.0.0", "d1", time),
                TestStates.deployed(service, dev, "2.0.0", "d2", time)));

        DeployedComponentsPage page = queries.getComponents(null, "jme", false, 1, 2);

        assertThat(page.items()).extracting(DeployedComponent::componentName, DeployedComponent::version)
                .containsExactly(tuple("other", "1.0.0"), tuple("service", "2.0.0"));
        assertThat(page.total()).isEqualTo(5);
        assertThat(page.nextOffset()).isEqualTo(3);
    }

    @Test
    void getComponents_lastPage_hasNoNextOffset() {
        when(stateRepository.countDeployedComponents(dev, null, true)).thenReturn(3L);
        when(stateRepository.findDeployedComponents(dev, null, true, 2, 2)).thenReturn(List.of(
                TestStates.undeployed(service, dev, "u1", ZonedDateTime.parse("2026-11-29T08:00:00+01:00"))));

        DeployedComponentsPage page = queries.getComponents("dev", null, true, 2, 2);

        assertThat(page.items()).extracting(DeployedComponent::status).containsExactly(DeploymentStatus.UNDEPLOYED);
        assertThat(page.nextOffset()).isNull();
    }

    @Test
    void getComponents_reportsAnUnknownSystem() {
        assertError(() -> queries.getComponents(null, "unknown", false, 0, 10), "SYSTEM_NOT_FOUND", "'unknown'");
    }

    @Test
    void getComponents_pagesWithOffsetAndLimit() {
        when(stateRepository.countDeployedComponents(dev, null, false)).thenReturn(5L);
        when(stateRepository.findDeployedComponents(dev, null, false, 2, 2)).thenReturn(List.of());

        DeployedComponentsPage page = queries.getComponents("DEV", null, false, 2, 2);

        assertThat(page.total()).isEqualTo(5);
        assertThat(page.offset()).isEqualTo(2);
        assertThat(page.limit()).isEqualTo(2);
        assertThat(page.nextOffset()).as("no next page from an empty page, so a caller cannot loop forever").isNull();
        assertThat(page.source().name()).isEqualTo("deploymentlog-test");
    }

    @Test
    void getComponents_beyondTheLastEntry_doesNotQueryTheRows() {
        when(stateRepository.countDeployedComponents(null, system, true)).thenReturn(3L);

        DeployedComponentsPage page = queries.getComponents(null, "jme", true, 3, 10);

        assertThat(page.items()).isEmpty();
        assertThat(page.total()).isEqualTo(3);
        assertThat(page.nextOffset()).isNull();
        verify(stateRepository, never()).findDeployedComponents(any(), any(), anyBoolean(), anyLong(), anyInt());
    }

    @Test
    void listed_truncatesLongLists() {
        assertThat(DeploymentLogQueries.listed(Stream.of())).isEqualTo("none");
        assertThat(DeploymentLogQueries.listed(Stream.of("a", "b"))).isEqualTo("a, b");
        assertThat(DeploymentLogQueries.listed(IntStream.range(0, 53).mapToObj(i -> "c" + i)))
                .startsWith("c0, c1, ").endsWith("c49 and 3 more");
    }

    private static Environment environment(String name, int stagingOrder) {
        Environment environment = new Environment(name);
        environment.setStagingOrder(stagingOrder);
        return environment;
    }

    private static void assertError(Runnable call, String code, String messagePart) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(McpToolException.class, e -> {
            assertThat(e.getCode()).isEqualTo(code);
            assertThat(e.getMessage()).contains(messagePart);
        });
    }
}
