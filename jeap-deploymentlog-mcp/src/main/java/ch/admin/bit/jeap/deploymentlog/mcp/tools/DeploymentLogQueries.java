package ch.admin.bit.jeap.deploymentlog.mcp.tools;

import ch.admin.bit.jeap.db.tx.TransactionalReadReplica;
import ch.admin.bit.jeap.deploymentlog.domain.Component;
import ch.admin.bit.jeap.deploymentlog.domain.Environment;
import ch.admin.bit.jeap.deploymentlog.domain.EnvironmentComponentVersionStateRepository;
import ch.admin.bit.jeap.deploymentlog.domain.System;
import lombok.RequiredArgsConstructor;

import java.util.List;

/**
 * Read-only queries behind the current-state tools. Each query runs in one read-replica transaction, so the lazy
 * associations of the entities can be mapped to the tool results before the transaction ends (the tool itself runs
 * on a separate thread of the MCP starter, with open-in-view disabled).
 */
@org.springframework.stereotype.Component
@RequiredArgsConstructor
public class DeploymentLogQueries {

    private final NameResolver names;
    private final EnvironmentComponentVersionStateRepository stateRepository;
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
     * @param environmentName optional environment filter
     * @param systemName      optional system filter
     */
    @TransactionalReadReplica(timeoutString = QueryTimeouts.READ_TIMEOUT_SECONDS)
    public ResultPage<DeployedComponent> getComponents(String environmentName, String systemName,
                                                       boolean includeUndeployed, long offset, int limit) {
        Environment environment = environmentName == null ? null : names.environment(environmentName);
        System system = systemName == null ? null : names.system(systemName);

        long total = stateRepository.countDeployedComponents(environment, system, includeUndeployed);
        List<DeployedComponent> items = offset >= total ? List.of() :
                stateRepository.findDeployedComponents(environment, system, includeUndeployed, offset, limit).stream()
                        .map(DeployedComponent::of)
                        .toList();
        return ResultPage.of(items, total, offset, limit, sources.current());
    }
}
