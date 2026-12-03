package ch.admin.bit.jeap.deploymentlog.domain;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Interface to be implemented by a persistence provider to access @{@link EnvironmentComponentVersionState}s
 */
public interface EnvironmentComponentVersionStateRepository {

    /**
     * Get all Compenents of a System, which have Successful-Deployments. A component undeployed from every
     * environment it was deployed to is left out.
     * @param system as System
     * @return List of Componentsd
     */
    List<Component> findComponentsBySystem(System system);

    Optional<EnvironmentComponentVersionState> findByEnvironmentAndComponent(Environment environment, Component component);

    List<EnvironmentComponentVersionState> findByComponentIn(Set<Component> components);

    EnvironmentComponentVersionState save(EnvironmentComponentVersionState environmentComponentVersionState);

    /**
     * Component version summaries of what is deployed on an environment. Undeployed components are excluded
     * unless {@code includeUndeployed} is set, which also fills in {@link ComponentVersionSummary#getUndeployed()}
     * and {@link ComponentVersionSummary#getUndeployedAt()}.
     */
    List<ComponentVersionSummary> getDeployedComponentsOnEnvironment(Environment environmentName, boolean includeUndeployed);

    /**
     * Snapshot rows - one per component and environment - optionally restricted to an environment and/or a
     * system, with component, system, environment, component version and deployment initialized. Rows are ordered
     * by system name, component name, environment staging order, environment name and finally row id, so that
     * offset-based paging is stable. Undeployed components (tombstones) are excluded unless
     * {@code includeUndeployed} is set.
     *
     * @param environment       restricts the rows to this environment, or {@code null} for all environments
     * @param system            restricts the rows to the components of this system, or {@code null} for all systems
     * @param includeUndeployed whether to include tombstones of undeployed components
     * @param offset            number of rows to skip, at least 0
     * @param limit             maximum number of rows to return, at least 1
     */
    List<EnvironmentComponentVersionState> findDeployedComponents(Environment environment, System system,
                                                                  boolean includeUndeployed, long offset, int limit);

    /**
     * The number of rows {@link #findDeployedComponents} would return without offset and limit.
     */
    long countDeployedComponents(Environment environment, System system, boolean includeUndeployed);

    /**
     * The number of components currently deployed per system and environment. Undeployed components (tombstones)
     * are not counted; a system and environment without any deployed component has no entry.
     */
    List<DeployedComponentCount> countDeployedComponentsPerSystemAndEnvironment();

    /**
     * Deletes the tombstones of components undeployed before the given instant, so they are no longer reported
     * as undeployed at all. Returns the number of tombstones deleted.
     */
    int deleteUndeployedBefore(ZonedDateTime undeployedBefore);
}
