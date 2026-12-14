package ch.admin.bit.jeap.deploymentlog.mcp.tools;

import ch.admin.bit.jeap.deploymentlog.domain.Component;
import ch.admin.bit.jeap.deploymentlog.domain.ComponentRepository;
import ch.admin.bit.jeap.deploymentlog.domain.Environment;
import ch.admin.bit.jeap.deploymentlog.domain.EnvironmentRepository;
import ch.admin.bit.jeap.deploymentlog.domain.System;
import ch.admin.bit.jeap.deploymentlog.domain.SystemService;
import ch.admin.bit.jeap.deploymentlog.domain.exception.AmbiguousSystemNameException;
import ch.admin.bit.jeap.deploymentlog.domain.exception.SystemNotFoundException;
import ch.admin.bit.jeap.mcp.McpToolException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class NameResolverTest {

    private final SystemService systemService = mock(SystemService.class);
    private final EnvironmentRepository environmentRepository = mock(EnvironmentRepository.class);
    private final ComponentRepository componentRepository = mock(ComponentRepository.class);
    private final NameResolver names = new NameResolver(systemService, environmentRepository, componentRepository);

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
    void environments_areMatchedExactlyFirst_thenCaseInsensitivelyIfUnambiguous() {
        Environment lowerCaseDev = environment("dev", 5);
        when(environmentRepository.findAll()).thenReturn(List.of(dev, lowerCaseDev, ref));

        assertThat(names.environment("dev")).isSameAs(lowerCaseDev);
        assertThat(names.environment("DEV")).isSameAs(dev);
        assertThat(names.environment("ref")).isSameAs(ref);
        assertError(() -> names.environment("Dev"), "ENVIRONMENT_NOT_FOUND", "No environment named 'Dev'");
    }

    @Test
    void unknownEnvironment_listsTheKnownEnvironmentsInStagingOrder() {
        assertError(() -> names.environment("ABN"), "ENVIRONMENT_NOT_FOUND", "Known environments: DEV, REF, PROD.");
    }

    @Test
    void systems_areResolvedBySystemService() {
        assertThat(names.system("jme")).isSameAs(system);
        assertError(() -> names.system("unknown"), "SYSTEM_NOT_FOUND", "'unknown'");
        assertError(() -> names.system("unknown"), "SYSTEM_NOT_FOUND", "get_systems lists the systems");
    }

    @Test
    void ambiguousSystemName_namesTheCandidates() throws SystemNotFoundException {
        when(systemService.retrieveSystemByName("BORDERGUARD"))
                .thenThrow(new AmbiguousSystemNameException("BORDERGUARD", List.of("Borderguard", "borderguard")));

        assertError(() -> names.system("BORDERGUARD"), "AMBIGUOUS_SYSTEM_NAME", "'BORDERGUARD'");
        assertError(() -> names.system("BORDERGUARD"), "AMBIGUOUS_SYSTEM_NAME", "Borderguard, borderguard");
    }

    @Test
    void componentOfASystem_isMatchedExactly_andUnknownOnesListTheComponentsOfTheSystem() {
        assertThat(names.component(system, "service")).isSameAs(service);
        assertError(() -> names.component(system, "Service"), "COMPONENT_NOT_FOUND",
                "System 'jme' has no component named 'Service' (component names are case-sensitive). Its components: service.");
    }

    @Test
    void componentWithoutSystem_mustExistInExactlyOneSystem() {
        assertThat(names.component("service")).isSameAs(service);
        assertError(() -> names.component("other"), "COMPONENT_NOT_FOUND", "Pass systemName");

        when(componentRepository.findByName("service")).thenReturn(List.of(service, new Component("service", new System("abc"))));
        assertError(() -> names.component("service"), "AMBIGUOUS_COMPONENT", "several systems: abc, jme.");
    }

    @Test
    void componentName_mustExist_butMayBeUsedInSeveralSystems() {
        when(componentRepository.findByName("service")).thenReturn(List.of(service, new Component("service", new System("abc"))));

        assertThat(names.componentName("service")).isEqualTo("service");
        assertError(() -> names.componentName("other"), "COMPONENT_NOT_FOUND", "No component named 'other'");
    }

    @Test
    void listed_truncatesLongLists() {
        assertThat(NameResolver.listed(Stream.of())).isEqualTo("none");
        assertThat(NameResolver.listed(Stream.of("a", "b"))).isEqualTo("a, b");
        assertThat(NameResolver.listed(IntStream.range(0, 53).mapToObj(i -> "c" + i)))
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
