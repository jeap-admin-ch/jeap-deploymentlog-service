package ch.admin.bit.jeap.deploymentlog.domain;

import ch.admin.bit.jeap.db.tx.TransactionalReadReplica;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class ArtifactVersionService {

    private final ArtifactVersionRepository artifactVersionRepository;
    private final ApplicationEventPublisher eventPublisher;

    @TransactionalReadReplica
    public Optional<ArtifactVersion> findById(UUID id) {
        log.debug("Find the artifactVersion with id '{}'", id);
        return artifactVersionRepository.findById(id);
    }

    @Transactional
    public void saveArtifactVersion(UUID artifactVersionId, String coordinates, String buildJobLink) {
        final ArtifactVersion artifactVersion = ArtifactVersion.builder()
                .id(artifactVersionId)
                .coordinates(coordinates)
                .buildJobLink(buildJobLink)
                .build();
        artifactVersionRepository.save(artifactVersion);
        // The build job link is joined to the deployments by coordinates when read, so theirs changes
        eventPublisher.publishEvent(DeploymentPayloadsChangedEvent.coordinates(coordinates));
    }

}
