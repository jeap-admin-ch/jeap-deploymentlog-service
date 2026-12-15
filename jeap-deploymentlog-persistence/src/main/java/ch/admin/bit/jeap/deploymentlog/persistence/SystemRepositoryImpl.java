package ch.admin.bit.jeap.deploymentlog.persistence;

import ch.admin.bit.jeap.deploymentlog.domain.exception.AmbiguousSystemNameException;
import ch.admin.bit.jeap.deploymentlog.domain.System;
import ch.admin.bit.jeap.deploymentlog.domain.SystemRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.StreamSupport;

import static java.util.stream.Collectors.toList;

@Component
@RequiredArgsConstructor
public class SystemRepositoryImpl implements SystemRepository {

    private final JpaSystemRepository jpaSystemRepository;

    @Override
    public System getById(UUID systemId) {
        return jpaSystemRepository.findById(systemId).orElseThrow();
    }

    @Override
    public Optional<System> findById(UUID systemId) {
        return jpaSystemRepository.findById(systemId);
    }

    /**
     * The exact name first: two systems may have names that differ only in case, and each of them is still found by its
     * own name.
     */
    @Override
    public Optional<System> findByNameIgnoreCase(String name) {
        Optional<System> exact = jpaSystemRepository.findByName(name);
        if (exact.isPresent()) {
            return exact;
        }
        List<System> ignoringCase = jpaSystemRepository.findAllByNameIgnoreCase(name);
        if (ignoringCase.size() > 1) {
            throw new AmbiguousSystemNameException(name, ignoringCase.stream().map(System::getName).sorted().toList());
        }
        return ignoringCase.stream().findFirst();
    }

    @Override
    public boolean existsByNameIgnoreCase(String name) {
        return jpaSystemRepository.existsByNameIgnoreCase(name);
    }

    @Override
    public System save(System system) {
        return jpaSystemRepository.save(system);
    }

    public List<System> findAll() {
        return StreamSupport
                .stream(jpaSystemRepository.findAll().spliterator(), false)
                .collect(toList());
    }

    @Override
    public List<System> findAllWithSystemGroup() {
        return jpaSystemRepository.findAllWithSystemGroup();
    }

    @Override
    public List<System> findAllWithAliases() {
        return jpaSystemRepository.findAllWithAliases();
    }

    @Override
    public List<UUID> getAllSystemIds() {
        return jpaSystemRepository.getAllSystemIds();
    }

    @Override
    public Optional<System> findByIdWithAliases(UUID systemId) {
        return jpaSystemRepository.findWithAliasesById(systemId);
    }

    @Override
    public void delete(System system){
        jpaSystemRepository.delete(system);
    }
}
