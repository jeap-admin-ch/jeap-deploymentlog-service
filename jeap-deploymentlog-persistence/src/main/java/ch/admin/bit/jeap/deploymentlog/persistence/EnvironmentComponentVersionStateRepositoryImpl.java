package ch.admin.bit.jeap.deploymentlog.persistence;

import ch.admin.bit.jeap.deploymentlog.domain.System;
import ch.admin.bit.jeap.deploymentlog.domain.*;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@org.springframework.stereotype.Component
@RequiredArgsConstructor
public class EnvironmentComponentVersionStateRepositoryImpl implements EnvironmentComponentVersionStateRepository {

    /**
     * Placeholder id for a filter that is not applied, see {@link JpaEnvironmentComponentVersionStateRepository#findDeployedComponents}.
     */
    private static final UUID NO_FILTER = new UUID(0L, 0L);

    private final JpaEnvironmentComponentVersionStateRepository jpaEnvironmentComponentVersionStateRepository;

    @Override
    public List<Component> findComponentsBySystem(System system) {
        return jpaEnvironmentComponentVersionStateRepository.findComponentsBySystemId(system.getId());
    }

    @Override
    public Optional<EnvironmentComponentVersionState> findByEnvironmentAndComponent(Environment environment, Component component) {
        return jpaEnvironmentComponentVersionStateRepository.findByEnvironmentAndComponent(environment, component);
    }

    @Override
    public List<EnvironmentComponentVersionState> findByComponentIn(Set<Component> components) {
        return jpaEnvironmentComponentVersionStateRepository.findByComponentIn(components);
    }

    @Override
    public EnvironmentComponentVersionState save(EnvironmentComponentVersionState environmentComponentVersionState) {
        return jpaEnvironmentComponentVersionStateRepository.save(environmentComponentVersionState);
    }

    @Override
    public List<ComponentVersionSummary> getDeployedComponentsOnEnvironment(Environment environment, boolean includeUndeployed) {
        return jpaEnvironmentComponentVersionStateRepository.getDeployedComponentsOnEnvironment(environment.getId(), includeUndeployed);
    }

    @Override
    public List<EnvironmentComponentVersionState> findDeployedComponents(Environment environment, System system,
                                                                         boolean includeUndeployed, long offset, int limit) {
        return jpaEnvironmentComponentVersionStateRepository.findDeployedComponents(
                environment != null, idOrPlaceholder(environment == null ? null : environment.getId()),
                system != null, idOrPlaceholder(system == null ? null : system.getId()),
                includeUndeployed, new OffsetLimitPageRequest(offset, limit));
    }

    @Override
    public long countDeployedComponents(Environment environment, System system, boolean includeUndeployed) {
        return jpaEnvironmentComponentVersionStateRepository.countDeployedComponents(
                environment != null, idOrPlaceholder(environment == null ? null : environment.getId()),
                system != null, idOrPlaceholder(system == null ? null : system.getId()),
                includeUndeployed);
    }

    @Override
    public List<DeployedComponentCount> countDeployedComponentsPerSystemAndEnvironment() {
        return jpaEnvironmentComponentVersionStateRepository.countDeployedComponentsPerSystemAndEnvironment();
    }

    private static UUID idOrPlaceholder(UUID id) {
        return id != null ? id : NO_FILTER;
    }

    @Override
    @Transactional
    public int deleteUndeployedBefore(ZonedDateTime undeployedBefore) {
        return jpaEnvironmentComponentVersionStateRepository.deleteUndeployedBefore(undeployedBefore);
    }
}
