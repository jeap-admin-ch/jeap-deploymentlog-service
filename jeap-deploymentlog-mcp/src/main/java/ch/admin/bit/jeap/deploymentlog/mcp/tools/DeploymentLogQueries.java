package ch.admin.bit.jeap.deploymentlog.mcp.tools;

import ch.admin.bit.jeap.db.tx.TransactionalReadReplica;
import ch.admin.bit.jeap.deploymentlog.domain.Component;
import ch.admin.bit.jeap.deploymentlog.domain.DeployedComponentCount;
import ch.admin.bit.jeap.deploymentlog.domain.Environment;
import ch.admin.bit.jeap.deploymentlog.domain.EnvironmentComponentVersionStateRepository;
import ch.admin.bit.jeap.deploymentlog.domain.EnvironmentRepository;
import ch.admin.bit.jeap.deploymentlog.domain.System;
import ch.admin.bit.jeap.deploymentlog.domain.SystemRepository;
import lombok.RequiredArgsConstructor;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.StreamSupport;

import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.toMap;

/**
 * Read-only queries behind the current-state tools. Each query runs in one read-replica transaction, so the lazy
 * associations of the entities can be mapped to the tool results before the transaction ends (the tool itself runs
 * on a separate thread of the MCP starter, with open-in-view disabled).
 */
@org.springframework.stereotype.Component
@RequiredArgsConstructor
public class DeploymentLogQueries {

    private static final Comparator<System> BY_NAME = Comparator.comparing(System::getName, String.CASE_INSENSITIVE_ORDER)
            .thenComparing(System::getName);

    private final NameResolver names;
    private final EnvironmentComponentVersionStateRepository stateRepository;
    private final SystemRepository systemRepository;
    private final EnvironmentRepository environmentRepository;
    private final SourceProvider sources;

    /**
     * @param systemName optional; needed only if the component name exists in several systems
     */
    @TransactionalReadReplica(timeoutString = QueryTimeouts.READ_TIMEOUT_SECONDS)
    public DeployedVersion getDeployedVersion(String componentName, String environmentName, String systemName) {
        Environment environment = names.environment(environmentName);
        Component component = systemName != null
                ? names.component(names.system(systemName), componentName)
                : names.component(componentName);
        DeployedComponent deployedComponent = stateRepository.findByEnvironmentAndComponent(environment, component)
                .map(DeployedComponent::of)
                .orElseGet(() -> DeployedComponent.notDeployed(component.getSystem().getName(), component.getName(), environment.getName()));
        return DeployedVersion.of(deployedComponent, sources.current());
    }

    /**
     * @param systemName      the system whose components are listed
     * @param environmentName optional environment filter
     */
    @TransactionalReadReplica(timeoutString = QueryTimeouts.READ_TIMEOUT_SECONDS)
    public ResultPage<DeployedComponent, ComponentFilters> getComponents(String systemName, String environmentName,
                                                                         boolean includeUndeployed, long offset, int limit) {
        System system = names.system(systemName);
        Environment environment = environmentName == null ? null : names.environment(environmentName);
        ComponentFilters filters = ComponentFilters.of(system, environment, includeUndeployed);

        long total = stateRepository.countDeployedComponents(environment, system, includeUndeployed);
        List<DeployedComponent> items = offset >= total ? List.of() :
                stateRepository.findDeployedComponents(environment, system, includeUndeployed, offset, limit).stream()
                        .map(DeployedComponent::of)
                        .map(component -> component.withoutFilteredFields(filters))
                        .toList();
        return ResultPage.of(filters, items, total, offset, limit, sources.current());
    }

    /**
     * All systems with their aliases and the number of components deployed on each environment.
     */
    @TransactionalReadReplica(timeoutString = QueryTimeouts.READ_TIMEOUT_SECONDS)
    public SystemList getSystems() {
        List<Environment> environments = StreamSupport.stream(environmentRepository.findAll().spliterator(), false)
                .sorted(NameResolver.STAGING_ORDER)
                .toList();
        Map<UUID, Map<UUID, Long>> countsBySystem = stateRepository.countDeployedComponentsPerSystemAndEnvironment().stream()
                .collect(groupingBy(DeployedComponentCount::getSystemId,
                        toMap(DeployedComponentCount::getEnvironmentId, DeployedComponentCount::getComponentCount)));
        List<SystemOverview> systems = systemRepository.findAllWithAliases().stream()
                .sorted(BY_NAME)
                .map(system -> SystemOverview.of(system, environments, countsBySystem.getOrDefault(system.getId(), Map.of())))
                .toList();
        return SystemList.of(systems, sources.current());
    }
}
