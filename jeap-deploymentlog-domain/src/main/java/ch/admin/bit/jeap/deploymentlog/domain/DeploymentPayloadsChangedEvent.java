package ch.admin.bit.jeap.deploymentlog.domain;

import java.time.ZonedDateTime;
import java.util.Set;
import java.util.UUID;

/**
 * Something the docs API delivers about deployments changed. Published inside the writing transaction; the docs API
 * queues the affected deployments, systems or days in that transaction, before it commits, and recomputes their
 * entity tags after the commit, outside it.
 *
 * @param deploymentIds         deployments recorded or changed
 * @param coordinates           deployment unit coordinates a build job link was published for
 * @param referenceIdentifiers  reference identifiers a reference was published for
 * @param systemIds             systems renamed or merged into, which changes all their deployments
 * @param removedStartedAt      start times of deployments removed, whose days lose them
 */
public record DeploymentPayloadsChangedEvent(Set<UUID> deploymentIds,
                                             Set<String> coordinates,
                                             Set<String> referenceIdentifiers,
                                             Set<UUID> systemIds,
                                             Set<ZonedDateTime> removedStartedAt) {

    public static DeploymentPayloadsChangedEvent deployment(UUID deploymentId) {
        return new DeploymentPayloadsChangedEvent(Set.of(deploymentId), Set.of(), Set.of(), Set.of(), Set.of());
    }

    public static DeploymentPayloadsChangedEvent coordinates(String coordinates) {
        return new DeploymentPayloadsChangedEvent(Set.of(), Set.of(coordinates), Set.of(), Set.of(), Set.of());
    }

    public static DeploymentPayloadsChangedEvent referenceIdentifier(String referenceIdentifier) {
        return new DeploymentPayloadsChangedEvent(Set.of(), Set.of(), Set.of(referenceIdentifier), Set.of(), Set.of());
    }

    public static DeploymentPayloadsChangedEvent system(UUID systemId) {
        return new DeploymentPayloadsChangedEvent(Set.of(), Set.of(), Set.of(), Set.of(systemId), Set.of());
    }

    public static DeploymentPayloadsChangedEvent removed(Set<ZonedDateTime> startedAt) {
        return new DeploymentPayloadsChangedEvent(Set.of(), Set.of(), Set.of(), Set.of(), Set.copyOf(startedAt));
    }
}
