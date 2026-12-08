package ch.admin.bit.jeap.deploymentlog.domain;

import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ReferenceService {

    private final ReferenceRepository referenceRepository;
    private final ApplicationEventPublisher eventPublisher;

    public boolean referenceExistsById(UUID referenceId) {
        return referenceRepository.existsById(referenceId);
    }

    @Transactional
    public void saveReference(UUID id, ReferenceType type, String referenceIdentifier, String uri) {
        referenceRepository.save(Reference.builder()
                .id(id)
                .type(type)
                .referenceIdentifier(referenceIdentifier)
                .uri(uri)
                .build());
        // References are joined to the deployments by their reference identifier when read, so theirs changes
        eventPublisher.publishEvent(DeploymentPayloadsChangedEvent.referenceIdentifier(referenceIdentifier));
    }
}
