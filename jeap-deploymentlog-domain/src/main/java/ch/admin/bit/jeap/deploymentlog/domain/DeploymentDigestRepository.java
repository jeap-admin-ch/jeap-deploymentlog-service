package ch.admin.bit.jeap.deploymentlog.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The stored digests of the docs API: one per deployment payload, and one per day over the digests of its
 * deployments, and the queue of the deployments and days whose digests are to be recomputed.
 */
public interface DeploymentDigestRepository {

    /**
     * Stores the digest of a deployment, replacing the previous one.
     *
     * @return the day the deployment was stored under before, if it was
     */
    Optional<LocalDate> saveDeploymentDigest(UUID deploymentId, LocalDate day, String externalId, String digest);

    /**
     * @return the digests of the deployments of the day, in the order of the day's payload: by start, then external ID
     */
    List<String> findDeploymentDigestsOfDay(LocalDate day);

    void saveDayDigest(LocalDate day, int deployments, String digest);

    void deleteDay(LocalDate day);

    /**
     * @param from the first day to list, null for all
     * @return the days with deployments, oldest first
     */
    List<DeploymentDayDigest> findDays(LocalDate from);

    /**
     * @return the payload version and configuration the stored digests were computed for; version 0 before the first
     * computation
     */
    DigestState findDigestState();

    /**
     * Reads the state and locks it until the end of the caller's transaction, so that instances starting at once
     * decide one after the other.
     */
    DigestState lockDigestState();

    void saveDigestState(DigestState state);

    /**
     * Queues the deployments for recomputation, in the caller's transaction.
     */
    void queueDeployments(Collection<UUID> deploymentIds);

    /**
     * Queues the systems, whose deployments the processor queues in turn, in the caller's transaction.
     */
    void queueSystems(Collection<UUID> systemIds);

    /**
     * Queues the days for recomputation, in the caller's transaction.
     */
    void queueDays(Collection<LocalDate> days);

    /**
     * Queues every deployment not queued yet, for recomputation.
     */
    void queueAllDeployments();

    /**
     * Queues every deployment not queued yet that has no digest, or one computed before its last modification (a
     * creation or final state), e.g. recorded by an instance of a version without the docs API.
     */
    void queueDeploymentsWithoutCurrentDigest();

    /**
     * Queues every stored day, e.g. to drop the days whose deployments were deleted unnoticed.
     */
    void queueAllDays();

    /**
     * Queues every stored day whose count of deployments is not that of the digests stored for it: its deployments were
     * deleted by an instance of a version without the docs API.
     */
    void queueDaysWithoutCurrentDigest();

    /**
     * Gives the entries set aside after failing another chance.
     */
    void resetAttempts();

    /**
     * @return the oldest queue entries that failed in fewer than {@code maxAttempts} runs and whose retry is due
     */
    List<PendingDigest> findDue(int limit, int maxAttempts, Instant now);

    void deletePending(Collection<Long> ids);

    /**
     * Counts a failed run of the entry.
     *
     * @return the runs it failed in
     */
    int recordFailedAttempt(long id, Instant nextAttemptAt);

    /**
     * @param payloadVersion the version of the deployment payload the digests were computed for
     * @param fingerprint    the digest over the payload version and the configuration the payloads embed
     */
    record DigestState(int payloadVersion, String fingerprint) {
    }

    record DeploymentDayDigest(LocalDate day, int deployments, String digest) {
    }

    /**
     * Exactly one of the three is set.
     *
     * @param deploymentId the deployment to recompute
     * @param systemId     the system whose deployments to queue
     * @param day          the day to recompute
     * @param attempts     the runs the entry failed in
     */
    record PendingDigest(long id, UUID deploymentId, UUID systemId, LocalDate day, int attempts) {
    }
}
