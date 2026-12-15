package ch.admin.bit.jeap.deploymentlog.domain;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Interface to be implemented by a persistence provider to access @{@link System}s
 */
public interface SystemRepository {

    /**
     * The system of exactly this name, otherwise the only one with this name ignoring case.
     *
     * @throws ch.admin.bit.jeap.deploymentlog.domain.exception.AmbiguousSystemNameException if no system has exactly this name and several have it ignoring case
     */
    Optional<System> findByNameIgnoreCase(String name);

    /**
     * Whether any system has this name ignoring case: for checks whether a name is taken, which, unlike
     * {@link #findByNameIgnoreCase}, do not resolve the name to one system.
     */
    boolean existsByNameIgnoreCase(String name);

    Optional<System> findById(UUID systemId);

    System getById(UUID systemId);

    System save(System system);

    List<System> findAll();

    List<System> findAllWithSystemGroup();

    /**
     * All systems, with their aliases initialized.
     */
    List<System> findAllWithAliases();

    List<UUID> getAllSystemIds();

    /**
     * One system, with its aliases initialized.
     */
    Optional<System> findByIdWithAliases(UUID systemId);

    void delete(System system);
}
