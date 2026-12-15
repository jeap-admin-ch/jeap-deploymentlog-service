package ch.admin.bit.jeap.deploymentlog.persistence;

import ch.admin.bit.jeap.deploymentlog.domain.System;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.repository.CrudRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
interface JpaSystemRepository extends CrudRepository<System, UUID> {

    Optional<System> findByName(String name);

    List<System> findAllByNameIgnoreCase(String name);

    boolean existsByNameIgnoreCase(String name);

    @Query("select system.id from System system")
    List<UUID> getAllSystemIds();

    @EntityGraph(attributePaths = "systemGroup")
    @Query("select system from System system")
    List<System> findAllWithSystemGroup();

    @EntityGraph(attributePaths = "aliases")
    @Query("select system from System system")
    List<System> findAllWithAliases();

    @EntityGraph(attributePaths = "aliases")
    @Query("select system from System system where system.id = :id")
    Optional<System> findWithAliasesById(@Param("id") UUID id);
}
