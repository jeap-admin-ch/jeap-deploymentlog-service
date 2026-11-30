package ch.admin.bit.jeap.deploymentlog.mcp.tools;

import ch.admin.bit.jeap.db.tx.TransactionalReadReplica;
import ch.admin.bit.jeap.deploymentlog.domain.Component;
import ch.admin.bit.jeap.deploymentlog.domain.ComponentRepository;
import ch.admin.bit.jeap.deploymentlog.domain.Environment;
import ch.admin.bit.jeap.deploymentlog.domain.EnvironmentComponentVersionStateRepository;
import ch.admin.bit.jeap.deploymentlog.domain.EnvironmentRepository;
import ch.admin.bit.jeap.deploymentlog.domain.System;
import ch.admin.bit.jeap.deploymentlog.domain.SystemService;
import ch.admin.bit.jeap.deploymentlog.domain.exception.SystemNotFoundException;
import ch.admin.bit.jeap.mcp.McpToolException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

import static ch.admin.bit.jeap.deploymentlog.mcp.tools.ToolErrorCodes.*;

/**
 * Read-only queries behind the MCP tools. Each query runs in one read-replica transaction, so the lazy
 * associations of the entities can be mapped to the tool results before the transaction ends (the tool itself runs
 * on a separate thread of the MCP starter, with open-in-view disabled).
 */
@org.springframework.stereotype.Component
public class DeploymentLogQueries {

    /** Maximum number of names listed in an error message to let the caller correct a parameter. */
    static final int MAX_LISTED_NAMES = 50;

    private final SystemService systemService;
    private final EnvironmentRepository environmentRepository;
    private final ComponentRepository componentRepository;
    private final EnvironmentComponentVersionStateRepository stateRepository;
    private final String sourceName;
    private final Clock clock;

    @Autowired
    public DeploymentLogQueries(SystemService systemService,
                                EnvironmentRepository environmentRepository,
                                ComponentRepository componentRepository,
                                EnvironmentComponentVersionStateRepository stateRepository,
                                @Value("${spring.ai.mcp.server.name}") String sourceName) {
        this(systemService, environmentRepository, componentRepository, stateRepository, sourceName, Clock.systemDefaultZone());
    }

    DeploymentLogQueries(SystemService systemService,
                         EnvironmentRepository environmentRepository,
                         ComponentRepository componentRepository,
                         EnvironmentComponentVersionStateRepository stateRepository,
                         String sourceName,
                         Clock clock) {
        this.systemService = systemService;
        this.environmentRepository = environmentRepository;
        this.componentRepository = componentRepository;
        this.stateRepository = stateRepository;
        this.sourceName = sourceName;
        this.clock = clock;
    }

    /**
     * @param systemName optional; needed only if the component name exists in several systems
     */
    @TransactionalReadReplica
    public DeployedVersion getDeployedVersion(String componentName, String environmentName, String systemName) {
        Environment environment = resolveEnvironment(environmentName);
        Component component = systemName != null
                ? resolveComponent(resolveSystem(systemName), componentName)
                : resolveComponent(componentName);
        DeployedComponent deployedComponent = stateRepository.findByEnvironmentAndComponent(environment, component)
                .map(DeployedComponent::of)
                .orElseGet(() -> DeployedComponent.notDeployed(component.getSystem().getName(), component.getName(), environment.getName()));
        return DeployedVersion.of(deployedComponent, source());
    }

    /**
     * @param environmentName optional environment filter
     * @param systemName      optional system filter
     */
    @TransactionalReadReplica
    public DeployedComponentsPage getComponents(String environmentName, String systemName, boolean includeUndeployed,
                                                long offset, int limit) {
        Environment environment = environmentName == null ? null : resolveEnvironment(environmentName);
        System system = systemName == null ? null : resolveSystem(systemName);

        long total = stateRepository.countDeployedComponents(environment, system, includeUndeployed);
        List<DeployedComponent> items = offset >= total ? List.of() :
                stateRepository.findDeployedComponents(environment, system, includeUndeployed, offset, limit).stream()
                        .map(DeployedComponent::of)
                        .toList();
        long end = offset + items.size();
        Long nextOffset = !items.isEmpty() && end < total ? end : null;
        return new DeployedComponentsPage(items, total, offset, limit, nextOffset, source());
    }

    /**
     * Environment names are matched exactly first, then case-insensitively if that is unambiguous.
     */
    private Environment resolveEnvironment(String name) {
        List<Environment> environments = StreamSupport.stream(environmentRepository.findAll().spliterator(), false).toList();
        return environments.stream()
                .filter(environment -> environment.getName().equals(name))
                .findFirst()
                .or(() -> uniqueIgnoringCase(environments, name))
                .orElseThrow(() -> new McpToolException(ENVIRONMENT_NOT_FOUND,
                        "No environment named '%s'. Known environments: %s.".formatted(name, listed(environments.stream()
                                .sorted(Comparator.comparingInt(Environment::getStagingOrder).thenComparing(Environment::getName))
                                .map(Environment::getName)))));
    }

    private static Optional<Environment> uniqueIgnoringCase(List<Environment> environments, String name) {
        List<Environment> matches = environments.stream()
                .filter(environment -> environment.getName().equalsIgnoreCase(name))
                .toList();
        return matches.size() == 1 ? Optional.of(matches.getFirst()) : Optional.empty();
    }

    private System resolveSystem(String name) {
        try {
            return systemService.retrieveSystemByName(name);
        } catch (SystemNotFoundException e) {
            throw new McpToolException(SYSTEM_NOT_FOUND, ("No system named '%s'. System names are matched "
                    + "case-insensitively, aliases exactly.").formatted(name));
        }
    }

    private static Component resolveComponent(System system, String name) {
        return system.getComponents().stream()
                .filter(component -> component.getName().equals(name))
                .findFirst()
                .orElseThrow(() -> new McpToolException(COMPONENT_NOT_FOUND,
                        "System '%s' has no component named '%s' (component names are case-sensitive). Its components: %s."
                                .formatted(system.getName(), name, listed(system.getComponents().stream()
                                        .map(Component::getName).sorted()))));
    }

    private Component resolveComponent(String name) {
        List<Component> components = componentRepository.findByName(name);
        if (components.isEmpty()) {
            throw new McpToolException(COMPONENT_NOT_FOUND, ("No component named '%s' (component names are "
                    + "case-sensitive). Pass systemName to see the components of a system, or use get_components to "
                    + "list the deployed components.").formatted(name));
        }
        if (components.size() > 1) {
            throw new McpToolException(AMBIGUOUS_COMPONENT, "A component named '%s' exists in several systems: %s. Pass systemName to choose one."
                    .formatted(name, listed(components.stream().map(component -> component.getSystem().getName()).sorted())));
        }
        return components.getFirst();
    }

    private Source source() {
        return new Source(sourceName, OffsetDateTime.now(clock));
    }

    static String listed(Stream<String> names) {
        List<String> all = names.toList();
        if (all.isEmpty()) {
            return "none";
        }
        if (all.size() <= MAX_LISTED_NAMES) {
            return String.join(", ", all);
        }
        return String.join(", ", all.subList(0, MAX_LISTED_NAMES)) + " and " + (all.size() - MAX_LISTED_NAMES) + " more";
    }
}
