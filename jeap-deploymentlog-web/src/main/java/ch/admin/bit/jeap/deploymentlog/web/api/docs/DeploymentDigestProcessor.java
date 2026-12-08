package ch.admin.bit.jeap.deploymentlog.web.api.docs;

import ch.admin.bit.jeap.deploymentlog.domain.DeploymentDigestRepository.PendingDigest;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.core.DefaultLockingTaskExecutor;
import net.javacrumbs.shedlock.core.LockConfiguration;
import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.core.LockingTaskExecutor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.task.SimpleAsyncTaskExecutor;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Turns the queue of the docs API digests into stored digests.
 * <p>
 * Runs on a thread of its own, never in a write's transaction: after every commit that queued something, after the
 * start, on demand, and on a fixed delay as a safety net. Within the instance, the runs are serialized; across
 * instances, the ShedLock lock {@value #LOCK_NAME} lets one run at a time, so the stored digests have a single writer.
 * A request finding the lock taken retries shortly after, on the instance's only processing thread. An instance of an
 * older payload version, or with another configuration than the one that queued everything last, leaves the queue to
 * the others (see {@link DeploymentDigests#computesTheDigests()}). A failing batch is processed entry by entry, so that one
 * failing entry does not hold up the queue; a failed entry is retried after a delay that doubles with each failure
 * ({@code digest-retry-backoff}), and set aside after {@link DeploymentDigests#MAX_ATTEMPTS} failed runs until the next
 * start, recomputation or retry of the set aside entries ({@code digest-set-aside-retry-interval}). The runs use a
 * virtual thread of an executor the bean owns: when the context closes, no run starts, and a running one ends after its
 * current batch, before the data source closes. Failures count in {@code deploymentlog.docs-api.digests.error}, set
 * aside entries in {@code deploymentlog.docs-api.digests.set-aside}.
 */
@Component
@Slf4j
public class DeploymentDigestProcessor {

    static final String LOCK_NAME = "docsApiDigests";
    private static final int BATCH_SIZE = 200;
    private static final Duration LOCK_AT_MOST_FOR = Duration.ofMinutes(30);
    // Well below the lock's lifetime, so that a long recomputation never overlaps with another instance's run
    private static final Duration MAX_RUN_DURATION = Duration.ofMinutes(10);
    private static final Duration LOCK_RETRY_DELAY = Duration.ofSeconds(1);
    // A batch is a few seconds' work; the context's data source closes after this bean
    private static final Duration SHUTDOWN_TIMEOUT = Duration.ofSeconds(30);

    private final Duration lockRetryDelay;
    private final DeploymentDigests digests;
    private final LockingTaskExecutor lockingTaskExecutor;
    private final Counter errors;
    private final Counter setAside;
    private final boolean queueOutdatedOnStartup;
    private final AtomicBoolean requested = new AtomicBoolean();
    private final AtomicBoolean running = new AtomicBoolean();
    private final SimpleAsyncTaskExecutor executor;
    private volatile boolean stopping;

    @Autowired
    DeploymentDigestProcessor(DeploymentDigests digests, LockProvider lockProvider, MeterRegistry meterRegistry,
                              @Value("${jeap.deploymentlog.docs-api.recompute-digests-on-startup:true}")
                              boolean queueOutdatedOnStartup) {
        this(digests, lockProvider, meterRegistry, queueOutdatedOnStartup, LOCK_RETRY_DELAY);
    }

    DeploymentDigestProcessor(DeploymentDigests digests, LockProvider lockProvider, MeterRegistry meterRegistry,
                              boolean queueOutdatedOnStartup, Duration lockRetryDelay) {
        this.lockRetryDelay = lockRetryDelay;
        this.digests = digests;
        this.lockingTaskExecutor = new DefaultLockingTaskExecutor(lockProvider);
        this.errors = Counter.builder("deploymentlog.docs-api.digests.error")
                .description("Failed runs of the docs API digest processing")
                .register(meterRegistry);
        this.setAside = Counter.builder("deploymentlog.docs-api.digests.set-aside")
                .description("Docs API digest queue entries set aside after failing repeatedly")
                .register(meterRegistry);
        this.queueOutdatedOnStartup = queueOutdatedOnStartup;
        this.executor = new SimpleAsyncTaskExecutor("docs-api-digests-");
        this.executor.setVirtualThreads(true);
        this.executor.setTaskTerminationTimeout(SHUTDOWN_TIMEOUT.toMillis());
    }

    /**
     * Starts no run anymore, and waits for the running one to end after its current batch.
     */
    @PreDestroy
    void stop() {
        stopping = true;
        executor.close();
    }

    @EventListener(ApplicationReadyEvent.class)
    public void queueOutdatedOnStartup() {
        // Also without the scan: an instance of a newer payload version claims the stored digests
        if (digests.queueOutdated(queueOutdatedOnStartup)) {
            log.info("The stored docs API digests are not those of payload version {} and the configured links, "
                     + "recomputing them all", DeploymentDigests.PAYLOAD_VERSION);
        }
        requestProcessing();
    }

    /**
     * Queues every deployment and processes the queue in the background.
     */
    public void recomputeAll() {
        digests.queueAll();
        requestProcessing();
    }

    @Scheduled(fixedDelayString = "${jeap.deploymentlog.docs-api.digest-processing-interval:PT15S}",
            initialDelayString = "${jeap.deploymentlog.docs-api.digest-processing-interval:PT15S}")
    public void processScheduled() {
        // Not on the scheduler's thread, which the documentation generation jobs share
        requestProcessing();
    }

    /**
     * Gives the entries set aside after {@link DeploymentDigests#MAX_ATTEMPTS} failed runs another chance, without a
     * start: their failure may have been passing (e.g. lock or statement timeouts).
     */
    @Scheduled(fixedDelayString = "${jeap.deploymentlog.docs-api.digest-set-aside-retry-interval:PT1H}",
            initialDelayString = "${jeap.deploymentlog.docs-api.digest-set-aside-retry-interval:PT1H}")
    public void retrySetAside() {
        digests.retrySetAside();
        requestProcessing();
    }

    /**
     * Processes the queue on a thread of its own; returns at once.
     */
    void requestProcessing() {
        if (stopping) {
            return;
        }
        requested.set(true);
        try {
            executor.execute(this::drain);
        } catch (TaskRejectedException _) {
            // The context is closing: the next start processes the queue
            log.debug("Not processing the docs API digests, the executor is closed");
        }
    }

    private void drain() {
        // One thread per instance drains: a request arriving meanwhile only sets the flag, picked up by that thread.
        // The outer loop catches a request set after the inner loop's last check, but before the flag was released.
        while (!stopping && requested.get() && running.compareAndSet(false, true)) {
            try {
                while (!stopping && requested.getAndSet(false)) {
                    if (!runWithLock()) {
                        // Another instance runs: it may have read the queue before this request's entries were
                        // committed. Waiting keeps the flag, so this stays the instance's only thread polling the lock.
                        requested.set(true);
                        if (!sleep(lockRetryDelay)) {
                            return;
                        }
                    }
                }
            } finally {
                running.set(false);
            }
        }
    }

    /**
     * @return false if another instance holds the lock
     */
    private boolean runWithLock() {
        try {
            return lockingTaskExecutor.executeWithLock(this::processQueue,
                    new LockConfiguration(Instant.now(), LOCK_NAME, LOCK_AT_MOST_FOR, Duration.ZERO)).wasExecuted();
        } catch (VirtualMachineError e) {
            throw e;
        } catch (Throwable e) {
            errors.increment();
            log.error("Processing the docs API digests failed; the queued entries are retried in the next run", e);
            return true;
        }
    }

    private static boolean sleep(Duration duration) {
        try {
            Thread.sleep(duration);
            return true;
        } catch (InterruptedException _) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private Void processQueue() {
        if (!digests.computesTheDigests()) {
            log.debug("The stored docs API digests are those of a newer payload version or another configuration, "
                      + "leaving the queue to the instances computing them");
            return null;
        }
        Instant deadline = Instant.now().plus(MAX_RUN_DURATION);
        while (!stopping && Instant.now().isBefore(deadline)) {
            try {
                if (!digests.processBatch(BATCH_SIZE)) {
                    return null;
                }
            } catch (RuntimeException e) {
                log.warn("Processing a batch of the docs API digest queue failed, processing its entries one by one", e);
                processEntriesOneByOne();
                // The entries that failed are retried by the next run, not again in this one
                return null;
            }
        }
        return null;
    }

    private void processEntriesOneByOne() {
        for (PendingDigest entry : digests.findDue(BATCH_SIZE)) {
            if (stopping) {
                return;
            }
            try {
                digests.processEntry(entry);
            } catch (RuntimeException e) {
                errors.increment();
                int attempts = digests.recordFailedAttempt(entry, entry.attempts());
                if (attempts >= DeploymentDigests.MAX_ATTEMPTS) {
                    setAside.increment();
                    log.error("Setting aside the docs API digest queue entry {} after {} failed runs, until the next "
                              + "start or recomputation", entry, attempts, e);
                } else {
                    log.warn("The docs API digest queue entry {} failed in {} runs", entry, attempts, e);
                }
            }
        }
    }
}
