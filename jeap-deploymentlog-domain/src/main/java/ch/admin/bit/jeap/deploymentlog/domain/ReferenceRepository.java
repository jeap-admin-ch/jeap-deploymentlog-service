package ch.admin.bit.jeap.deploymentlog.domain;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface ReferenceRepository {

    boolean existsById(UUID id);

    List<Reference> findAllByReferenceIdentifier(String referenceIdentifier);

    List<Reference> findAllByReferenceIdentifierIn(Collection<String> referenceIdentifiers);

    void save(Reference build);
}
