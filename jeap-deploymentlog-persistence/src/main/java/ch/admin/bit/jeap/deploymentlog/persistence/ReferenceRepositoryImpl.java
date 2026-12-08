package ch.admin.bit.jeap.deploymentlog.persistence;

import ch.admin.bit.jeap.deploymentlog.domain.Reference;
import ch.admin.bit.jeap.deploymentlog.domain.ReferenceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class ReferenceRepositoryImpl implements ReferenceRepository {

    private final JpaReferenceRepository jpaReferenceRepository;

    @Override
    public boolean existsById(UUID id) {
        return jpaReferenceRepository.existsById(id);
    }

    @Override
    public List<Reference> findAllByReferenceIdentifier(String referenceIdentifier) {
        return jpaReferenceRepository.findAllByReferenceIdentifier(referenceIdentifier);
    }

    @Override
    public List<Reference> findAllByReferenceIdentifierIn(Collection<String> referenceIdentifiers) {
        return referenceIdentifiers.isEmpty() ? List.of()
                : jpaReferenceRepository.findAllByReferenceIdentifierIn(referenceIdentifiers);
    }

    @Override
    public void save(Reference reference) {
        jpaReferenceRepository.save(reference);
    }
}
