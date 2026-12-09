package ch.admin.bit.jeap.deploymentlog.web.api.docs;

import ch.admin.bit.jeap.deploymentlog.docgen.view.ExternalLinks;
import ch.admin.bit.jeap.deploymentlog.domain.Deployment;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentDigestRepository.DigestState;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentDigestRepository.PendingDigest;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentDigestRepository;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentRepository;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.DeploymentPayloadDto;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * The entity tags of deployments and of their days.
 * <p>
 * A deployment's tag is the digest of its payload without the tag. A day's tag is the digest over the tags of its
 * deployments, in the order of the day's payload, and stored, so that the day index answers from the stored tags
 * instead of assembling every deployment. The stored tags are written only by {@link #processBatch}, which
 * {@link DeploymentDigestProcessor} runs on one thread of one instance at a time.
 */
@Component
class DeploymentDigests {

    /**
     * The version of the deployment payload the stored digests were computed for. Increase it with every change to
     * the payload: the service then recomputes all digests after its start.
     */
    static final int PAYLOAD_VERSION = 3;

    /**
     * The runs a queue entry may fail in before it is set aside, logged, until the next start, recomputation or
     * retry of the set aside entries.
     */
    static final int MAX_ATTEMPTS = 5;

    // The retry of a failed entry doubles from this delay on: 5 attempts span a few minutes, not a burst of commits
    private static final int MAX_BACKOFF_DOUBLINGS = 10;

    private final DocsApiDtoFactory dtoFactory;
    private final DocsApiEtagSupport etagSupport;
    private final DeploymentRepository deploymentRepository;
    private final DeploymentDigestRepository digestRepository;
    private final Duration retryBackoff;
    private final String fingerprint;

    DeploymentDigests(DocsApiDtoFactory dtoFactory, DocsApiEtagSupport etagSupport,
                      DeploymentRepository deploymentRepository, DeploymentDigestRepository digestRepository,
                      ExternalLinks externalLinks,
                      @Value("${jeap.deploymentlog.docs-api.digest-retry-backoff:PT15S}") Duration retryBackoff) {
        this.dtoFactory = dtoFactory;
        this.etagSupport = etagSupport;
        this.deploymentRepository = deploymentRepository;
        this.digestRepository = digestRepository;
        this.retryBackoff = retryBackoff;
        this.fingerprint = computeFingerprint(externalLinks);
    }

    static LocalDate dayOf(ZonedDateTime startedAt) {
        return startedAt.withZoneSameInstant(DocsApiTime.ZONE).toLocalDate();
    }

    DeploymentPayloadDto payloadWithEtag(Deployment deployment) {
        return withEtag(dtoFactory.deployment(deployment));
    }

    /**
     * @return the payloads, in the order of {@code deployments}, their build job links loaded at once
     */
    List<DeploymentPayloadDto> payloadsWithEtag(List<Deployment> deployments) {
        return dtoFactory.deployments(deployments).stream().map(this::withEtag).toList();
    }

    private DeploymentPayloadDto withEtag(DeploymentPayloadDto payload) {
        return payload.withEtag(etagSupport.entityTagOf(payload));
    }

    static String dayEtag(List<String> deploymentEtags) {
        return DocsApiEtagSupport.entityTagOfBytes(String.join("\n", deploymentEtags).getBytes(StandardCharsets.UTF_8));
    }

    /**
     * What the stored digests depend on besides the data: the payload version, the payload's shape (so that a change of
     * the records re-queues everything even if the version was not increased) and the configured link roots, which
     * the payloads embed. Constant for the life of the instance.
     */
    String fingerprint() {
        return fingerprint;
    }

    private static String computeFingerprint(ExternalLinks externalLinks) {
        return DocsApiEtagSupport.entityTagOfBytes(("payload=" + PAYLOAD_VERSION
                                                    + "|shape=" + DocsApiPayloadShape.digest()
                                                    + "|" + externalLinks.configuration())
                .getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Queues every deployment without a current digest, and every deployment if the stored digests were computed for another
     * configuration or an older payload version. Leaves the digests of a newer payload version to the instances of
     * that version, as in a rolling upgrade or rollback.
     * <p>
     * Without the scan for the deployments and days without a current digest ({@code scanForOutdated}), a start
     * still makes this instance's payload version and configuration the stored one, and queues everything, if the
     * stored digests are of an older payload version or another configuration: otherwise the instances of both
     * versions would process the queue, and the unchanged deployments keep a digest of the old payload.
     *
     * @param scanForOutdated whether to queue the deployments and days without a current digest, too
     * @return whether everything was queued
     */
    @Transactional
    public boolean queueOutdated(boolean scanForOutdated) {
        String currentFingerprint = fingerprint();
        // Instances starting at once decide one after the other
        DigestState stored = digestRepository.lockDigestState();
        // A release may have fixed what made entries fail
        digestRepository.resetAttempts();
        if (stored.fingerprint().equals(currentFingerprint) || stored.payloadVersion() > PAYLOAD_VERSION) {
            if (scanForOutdated) {
                digestRepository.queueDeploymentsWithoutCurrentDigest();
                digestRepository.queueDaysWithoutCurrentDigest();
            }
            return false;
        }
        digestRepository.queueAllDeployments();
        digestRepository.queueAllDays();
        digestRepository.saveDigestState(new DigestState(PAYLOAD_VERSION, currentFingerprint));
        return true;
    }

    /**
     * Queues every deployment, and makes this instance's payload version and configuration the one the digests are
     * computed for, even if the stored one is newer: the operator's way back after a rollback.
     */
    @Transactional
    public void queueAll() {
        digestRepository.lockDigestState();
        digestRepository.resetAttempts();
        digestRepository.queueAllDeployments();
        // Also the days whose deployments were all deleted unnoticed: nothing else queues them
        digestRepository.queueAllDays();
        digestRepository.saveDigestState(new DigestState(PAYLOAD_VERSION, fingerprint()));
    }

    /**
     * Makes the entries set aside, or waiting for a retry, due again.
     */
    @Transactional
    public void retrySetAside() {
        // As every write of the queue's attempts, one after the other with the batches
        digestRepository.lockDigestState();
        digestRepository.resetAttempts();
    }

    /**
     * @return the oldest entries due: not set aside, and not waiting for the retry of a failed run
     */
    @Transactional(readOnly = true)
    public List<PendingDigest> findDue(int batchSize) {
        return digestRepository.findDue(batchSize, MAX_ATTEMPTS, Instant.now());
    }

    /**
     * Whether this instance computes the digests: the stored ones are of its payload version and configuration, or of
     * an older payload version, which it replaces. An instance of an older version, or with another configuration than
     * the one that queued everything last, leaves the queue alone, so that it stores no digests of another payload.
     */
    @Transactional(readOnly = true)
    public boolean computesTheDigests() {
        return computes(digestRepository.findDigestState());
    }

    private boolean computes(DigestState stored) {
        return stored.fingerprint().equals(fingerprint()) || stored.payloadVersion() < PAYLOAD_VERSION;
    }

    /**
     * Processes the oldest queue entries, in one transaction, and deletes exactly the entries read: an entry queued
     * meanwhile was committed with its change, and stays for the next batch.
     *
     * @return whether there was anything queued that this instance processed
     */
    @Transactional
    public boolean processBatch(int batchSize) {
        // Locked for the batch: an instance queueing everything for another payload waits for it, or is seen by it
        if (!computes(digestRepository.lockDigestState())) {
            return false;
        }
        List<PendingDigest> pending = digestRepository.findDue(batchSize, MAX_ATTEMPTS, Instant.now());
        process(pending);
        return !pending.isEmpty();
    }

    /**
     * Processes one queue entry in a transaction of its own, so that a failing entry does not hold up the others.
     */
    @Transactional
    public void processEntry(PendingDigest entry) {
        if (computes(digestRepository.lockDigestState())) {
            process(List.of(entry));
        }
    }

    /**
     * Counts the failed run and postpones the entry's retry, doubling the delay with each failure.
     *
     * @param failedBefore the runs the entry failed in before this one
     * @return the runs the entry failed in; at {@link #MAX_ATTEMPTS}, it is set aside
     */
    @Transactional
    public int recordFailedAttempt(PendingDigest entry, int failedBefore) {
        Duration delay = retryBackoff.multipliedBy(1L << Math.min(failedBefore, MAX_BACKOFF_DOUBLINGS));
        return digestRepository.recordFailedAttempt(entry.id(), Instant.now().plus(delay));
    }

    private void process(List<PendingDigest> pending) {
        if (pending.isEmpty()) {
            return;
        }
        Set<LocalDate> days = new HashSet<>();
        pending.stream().map(PendingDigest::day).filter(Objects::nonNull).forEach(days::add);
        // A renamed or merged system's deployments are queued here, not in the request that renamed it
        Set<UUID> systemDeploymentIds = new HashSet<>();
        pending.stream().map(PendingDigest::systemId).filter(Objects::nonNull)
                .forEach(systemId -> systemDeploymentIds.addAll(deploymentRepository.findIdsBySystemId(systemId)));
        digestRepository.queueDeployments(systemDeploymentIds);
        Set<UUID> deploymentIds = new HashSet<>();
        pending.stream().map(PendingDigest::deploymentId).filter(Objects::nonNull).forEach(deploymentIds::add);
        // A deleted deployment's digest went with it; its day was queued by the deletion. Loaded and mapped at once, so
        // that their collections and build job links are fetched in batches.
        List<Deployment> deployments = deploymentRepository.findAllById(deploymentIds);
        List<DeploymentPayloadDto> payloads = payloadsWithEtag(deployments);
        for (int index = 0; index < deployments.size(); index++) {
            Deployment deployment = deployments.get(index);
            LocalDate day = dayOf(deployment.getStartedAt());
            days.add(day);
            digestRepository.saveDeploymentDigest(deployment.getId(), day, deployment.getExternalId(),
                    payloads.get(index).etag()).ifPresent(days::add);
        }
        days.forEach(this::updateDay);
        digestRepository.deletePending(pending.stream().map(PendingDigest::id).toList());
    }

    private void updateDay(LocalDate day) {
        List<String> digests = digestRepository.findDeploymentDigestsOfDay(day);
        if (digests.isEmpty()) {
            digestRepository.deleteDay(day);
        } else {
            digestRepository.saveDayDigest(day, digests.size(), dayEtag(digests));
        }
    }
}
