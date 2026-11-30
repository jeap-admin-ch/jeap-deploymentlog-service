package ch.admin.bit.jeap.deploymentlog.domain;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Interface to be implemented by a persistence provider to access @{@link Component}s
 */
public interface ComponentRepository {

    Component save(Component component);

    void lockById(UUID componentId);

    Optional<Component> findById(UUID componentId);

    /**
     * All components with exactly this name. Component names are only unique within a system, so there may be
     * several, one per system.
     */
    List<Component> findByName(String name);
}
