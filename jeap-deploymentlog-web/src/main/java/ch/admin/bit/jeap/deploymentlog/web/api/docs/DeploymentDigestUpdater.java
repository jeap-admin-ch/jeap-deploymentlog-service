package ch.admin.bit.jeap.deploymentlog.web.api.docs;

import ch.admin.bit.jeap.deploymentlog.domain.DeploymentDigestRepository;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentPayloadsChangedEvent;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Keeps the stored digests of the docs API up to date: every write that changes a deployment payload publishes a
 * {@link DeploymentPayloadsChangedEvent}. Before that write's transaction commits, the affected deployments (or the
 * days of deleted ones, or the renamed or merged systems) are queued, in the same transaction, so no change is lost:
 * this queueing is part of the write and fails it if it fails. After the commit, {@link DeploymentDigestProcessor}
 * recomputes the digests outside it, so their computation neither slows down nor fails the write. A change published
 * outside a transaction is queued and processed at once, instead of being lost.
 */
@Component
@RequiredArgsConstructor
class DeploymentDigestUpdater {

    private final DeploymentRepository deploymentRepository;
    private final DeploymentDigestRepository digestRepository;
    private final DeploymentDigestProcessor processor;

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT, fallbackExecution = true)
    public void queue(DeploymentPayloadsChangedEvent event) {
        Set<UUID> deploymentIds = new HashSet<>(event.deploymentIds());
        event.coordinates().forEach(coordinates ->
                deploymentIds.addAll(deploymentRepository.findIdsByDeploymentUnitCoordinates(coordinates)));
        event.referenceIdentifiers().forEach(referenceIdentifier ->
                deploymentIds.addAll(deploymentRepository.findIdsByReferenceIdentifier(referenceIdentifier)));
        Set<LocalDate> removedDays = event.removedStartedAt().stream()
                .map(DeploymentDigests::dayOf)
                .collect(Collectors.toSet());

        digestRepository.queueDeployments(deploymentIds);
        // One entry per system: the processor queues its deployments, possibly thousands, outside this transaction
        digestRepository.queueSystems(event.systemIds());
        digestRepository.queueDays(removedDays);
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            // No commit follows to trigger the processing
            processor.requestProcessing();
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void process(DeploymentPayloadsChangedEvent event) {
        processor.requestProcessing();
    }
}
