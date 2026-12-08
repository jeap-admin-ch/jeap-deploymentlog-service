package ch.admin.bit.jeap.deploymentlog.docgen.view;

import ch.admin.bit.jeap.deploymentlog.domain.ArtifactVersion;
import ch.admin.bit.jeap.deploymentlog.domain.ArtifactVersionRepository;
import ch.admin.bit.jeap.deploymentlog.domain.Deployment;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentUnit;
import ch.admin.bit.jeap.deploymentlog.domain.Reference;
import ch.admin.bit.jeap.deploymentlog.domain.ReferenceRepository;
import ch.admin.bit.jeap.deploymentlog.domain.ReferenceType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The build job links of a deployment. They are not stored on the deployment but joined when read: references by the
 * deployment's reference identifiers, artifact versions by the coordinates of its deployment unit - so a link
 * published after the deployment still shows.
 * <p>
 * No transaction of its own: it joins the caller's, the writer's for the Confluence pages and the read replica's for
 * the docs API.
 */
@Component
@RequiredArgsConstructor
public class BuildJobLinkResolver {

    // Below the parameter limits of the databases
    private static final int CHUNK_SIZE = 500;

    private final ArtifactVersionRepository artifactVersionRepository;
    private final ReferenceRepository referenceRepository;

    public Set<String> buildJobLinks(DeploymentUnit deploymentUnit, Set<String> referenceIdentifiers) {
        Set<String> buildJobLinks = new HashSet<>();

        if (referenceIdentifiers != null) {
            referenceIdentifiers.forEach(refIdOnDeployment ->
                    buildJobLinks.addAll(referenceRepository.findAllByReferenceIdentifier(refIdOnDeployment).stream()
                            .filter(ref -> ref.getType() == ReferenceType.BUILD_JOB_LINK_BY_GIT_URL_AND_VERSION)
                            .map(Reference::getUri)
                            .collect(Collectors.toSet())));
        }

        if (!StringUtils.hasText(deploymentUnit.getCoordinates())) {
            return buildJobLinks;
        }
        buildJobLinks.addAll(artifactVersionRepository.findAllByCoordinates(deploymentUnit.getCoordinates()).stream()
                .map(ArtifactVersion::getBuildJobLink)
                .collect(Collectors.toSet()));
        return buildJobLinks;
    }

    /**
     * Loads the build job links of several deployments at once: two queries per chunk of reference identifiers and
     * coordinates, instead of queries per deployment.
     */
    public BuildJobLinks forDeployments(Collection<Deployment> deployments) {
        Set<String> referenceIdentifiers = new HashSet<>();
        Set<String> coordinates = new HashSet<>();
        deployments.forEach(deployment -> {
            if (deployment.getReferenceIdentifiers() != null) {
                referenceIdentifiers.addAll(deployment.getReferenceIdentifiers());
            }
            String deploymentCoordinates = deployment.getComponentVersion().getDeploymentUnit().getCoordinates();
            if (StringUtils.hasText(deploymentCoordinates)) {
                coordinates.add(deploymentCoordinates);
            }
        });
        Map<String, Set<String>> byReference = new HashMap<>();
        chunks(referenceIdentifiers).forEach(chunk -> referenceRepository.findAllByReferenceIdentifierIn(chunk).stream()
                .filter(ref -> ref.getType() == ReferenceType.BUILD_JOB_LINK_BY_GIT_URL_AND_VERSION)
                .forEach(ref -> byReference.computeIfAbsent(ref.getReferenceIdentifier(), key -> new HashSet<>())
                        .add(ref.getUri())));
        Map<String, Set<String>> byCoordinates = new HashMap<>();
        chunks(coordinates).forEach(chunk -> artifactVersionRepository.findAllByCoordinatesIn(chunk)
                .forEach(version -> byCoordinates.computeIfAbsent(version.getCoordinates(), key -> new HashSet<>())
                        .add(version.getBuildJobLink())));
        return new BuildJobLinks(byReference, byCoordinates);
    }

    private static List<List<String>> chunks(Set<String> values) {
        List<String> list = List.copyOf(values);
        List<List<String>> chunks = new ArrayList<>();
        for (int start = 0; start < list.size(); start += CHUNK_SIZE) {
            chunks.add(list.subList(start, Math.min(start + CHUNK_SIZE, list.size())));
        }
        return chunks;
    }

    /**
     * The build job links loaded for a set of deployments, by reference identifier and by coordinates.
     */
    public record BuildJobLinks(Map<String, Set<String>> byReference, Map<String, Set<String>> byCoordinates) {

        /**
         * The same links {@link #buildJobLinks(DeploymentUnit, Set)} finds, for a deployment of the loaded set.
         */
        public Set<String> of(DeploymentUnit deploymentUnit, Set<String> referenceIdentifiers) {
            Set<String> links = new HashSet<>();
            if (referenceIdentifiers != null) {
                referenceIdentifiers.forEach(identifier -> links.addAll(byReference.getOrDefault(identifier, Set.of())));
            }
            if (StringUtils.hasText(deploymentUnit.getCoordinates())) {
                links.addAll(byCoordinates.getOrDefault(deploymentUnit.getCoordinates(), Set.of()));
            }
            return links;
        }
    }
}
