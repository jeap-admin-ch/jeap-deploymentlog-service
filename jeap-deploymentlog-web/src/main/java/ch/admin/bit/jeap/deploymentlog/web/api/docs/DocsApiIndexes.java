package ch.admin.bit.jeap.deploymentlog.web.api.docs;

import ch.admin.bit.jeap.deploymentlog.domain.DocsIndexSnapshotRepository;
import ch.admin.bit.jeap.deploymentlog.domain.DocsIndexSnapshotRepository.IndexSnapshot;
import ch.admin.bit.jeap.deploymentlog.domain.StagingProperties;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.core.DefaultLockingTaskExecutor;
import net.javacrumbs.shedlock.core.LockConfiguration;
import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.core.LockingTaskExecutor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.task.SimpleAsyncTaskExecutor;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

/**
 * The systems and Jira projects indexes, computed in the background and served from the database.
 * <p>
 * To list the entity tag of every resource, these indexes compute every resource. Instead of a request paying that,
 * one instance at a time (ShedLock lock {@value #LOCK_NAME}) computes them every
 * {@code jeap.deploymentlog.docs-api.index-refresh-interval}, on a thread of its own, and stores them
 * ({@code docs_index_snapshot}); every request reads the stored index. An index lags behind the resources it lists by
 * up to the interval and the time to compute it: a consumer then reads a resource once more, and the next refresh
 * lists its current tag.
 * <p>
 * A request computes the index itself, as before, through {@link DocsApiIndexCache}, when the stored one is missing
 * (before the first refresh), older than {@code index-max-age} (the refresh failed or stopped), or computed by an
 * instance with another payload, index shape or configuration (a rolling upgrade): it is then not what this instance
 * would deliver.
 * <p>
 * When the instance shuts down, a running refresh stops before its next system or Jira project, so that its
 * transaction and its lock end while the data source is still open. A refresh on prod takes far longer than the
 * executor waits on close; stopped after that wait, it would fail against a closed data source and leave the lock
 * held for {@code lockAtMostFor}, so that no instance refreshed the indexes until then.
 */
@Component
@Slf4j
class DocsApiIndexes {

    static final String SYSTEM_INDEX = "systems";
    static final String JIRA_PROJECT_INDEX = "jira-projects";
    static final String LOCK_NAME = "docsApiIndexes";
    private static final Duration MIN_LOCK_AT_MOST_FOR = Duration.ofMinutes(30);
    // Two indexes, each attempted twice by @RetryOnDatabaseFailover (its default), each up to the refresh timeout
    private static final int MAX_COMPUTATIONS_PER_REFRESH = 2 * 2;
    private static final Duration LOCK_MARGIN = Duration.ofMinutes(5);
    private static final Duration SHUTDOWN_TIMEOUT = Duration.ofSeconds(30);

    private final DocsApiIndexComputation computation;
    private final DocsApiReader reader;
    private final DocsApiIndexCache indexCache;
    private final DocsApiEtagSupport etagSupport;
    private final DocsIndexSnapshotRepository snapshotRepository;
    private final DeploymentDigests digests;
    private final StagingProperties stagingProperties;
    private final LockingTaskExecutor lockingTaskExecutor;
    private final MeterRegistry meterRegistry;
    private final Counter errors;
    private final boolean refreshEnabled;
    private final Duration refreshInterval;
    private final Duration maxAge;
    private final String contextPath;
    private final String fingerprint;
    private final Duration lockAtMostFor;
    private final AtomicBoolean refreshing = new AtomicBoolean();
    private final SimpleAsyncTaskExecutor executor;
    private volatile boolean stopping;

    @SuppressWarnings("java:S107")
    DocsApiIndexes(DocsApiIndexComputation computation, DocsApiReader reader, DocsApiIndexCache indexCache,
                   DocsApiEtagSupport etagSupport, DocsIndexSnapshotRepository snapshotRepository,
                   DeploymentDigests digests, StagingProperties stagingProperties, LockProvider lockProvider,
                   MeterRegistry meterRegistry,
                   @Value("${jeap.deploymentlog.docs-api.index-refresh-enabled:true}") boolean refreshEnabled,
                   @Value("${jeap.deploymentlog.docs-api.index-refresh-interval:PT5M}") Duration refreshInterval,
                   @Value("${jeap.deploymentlog.docs-api.index-max-age:PT20M}") Duration maxAge,
                   @Value("${server.servlet.context-path:}") String contextPath,
                   @Value(DocsApiIndexComputation.REFRESH_TIMEOUT_SECONDS) long refreshTimeoutSeconds) {
        this.computation = computation;
        this.reader = reader;
        this.indexCache = indexCache;
        this.etagSupport = etagSupport;
        this.snapshotRepository = snapshotRepository;
        this.digests = digests;
        this.stagingProperties = stagingProperties;
        this.lockingTaskExecutor = new DefaultLockingTaskExecutor(lockProvider);
        this.meterRegistry = meterRegistry;
        this.errors = Counter.builder("deploymentlog.docs-api.index-refresh.error")
                .description("Failed background refreshes of the docs API indexes")
                .register(meterRegistry);
        this.refreshEnabled = refreshEnabled;
        this.refreshInterval = refreshInterval;
        this.maxAge = maxAge;
        this.contextPath = contextPath;
        this.fingerprint = computeFingerprint();
        this.lockAtMostFor = lockAtMostFor(refreshTimeoutSeconds, refreshInterval);
        this.executor = new SimpleAsyncTaskExecutor("docs-api-indexes-");
        this.executor.setVirtualThreads(true);
        this.executor.setTaskTerminationTimeout(SHUTDOWN_TIMEOUT.toMillis());
    }

    /**
     * Longer than a refresh can take, so that the lock never expires while one runs and a second instance starts
     * refreshing as well, and at least the refresh interval, so that it covers the half interval a refresh holds the
     * lock for at least (ShedLock rejects a lock held longer at least than at most).
     */
    static Duration lockAtMostFor(long refreshTimeoutSeconds, Duration refreshInterval) {
        Duration longestRefresh = Duration.ofSeconds(refreshTimeoutSeconds).multipliedBy(MAX_COMPUTATIONS_PER_REFRESH);
        return longest(longest(longestRefresh.plus(LOCK_MARGIN), MIN_LOCK_AT_MOST_FOR), refreshInterval);
    }

    private static Duration longest(Duration a, Duration b) {
        return a.compareTo(b) >= 0 ? a : b;
    }

    /**
     * Starts no refresh anymore, stops the running one before its next system or Jira project, and waits for it to
     * end, before the data source closes.
     */
    @PreDestroy
    void stop() {
        stopping = true;
        executor.close();
    }

    DocsApiEtagSupport.Serialized systems() {
        return get(SYSTEM_INDEX, reader::readSystemIndex);
    }

    DocsApiEtagSupport.Serialized jiraProjects() {
        return get(JIRA_PROJECT_INDEX, reader::readJiraProjectIndex);
    }

    private DocsApiEtagSupport.Serialized get(String index, Supplier<?> live) {
        IndexSnapshot snapshot = reader.readIndexSnapshot(index).orElse(null);
        if (snapshot != null && snapshot.fingerprint().equals(fingerprint())
            && snapshot.computedAt().plus(maxAge).isAfter(Instant.now())) {
            return new DocsApiEtagSupport.Serialized(snapshot.entityTag(), snapshot.body());
        }
        if (snapshot != null && refreshEnabled && snapshot.fingerprint().equals(fingerprint())) {
            log.warn("The stored docs API index {} was computed at {}, longer ago than {}; computing it per request",
                    index, snapshot.computedAt(), maxAge);
        }
        return indexCache.get(index, live);
    }

    /**
     * What a stored index depends on besides the data: that of the deployment payloads, the shape of the indexes and
     * resources, the staging configuration the version flows depend on, and the context path the links carry.
     * Constant for the life of the instance.
     */
    String fingerprint() {
        return fingerprint;
    }

    private String computeFingerprint() {
        return DocsApiEtagSupport.entityTagOfBytes(("digests=" + digests.fingerprint()
                                                    + "|indexes=" + DocsApiPayloadShape.indexDigest()
                                                    + "|flow=" + stagingProperties.isEnabled()
                                                    + "," + stagingProperties.getStartEnvironment()
                                                    + "," + stagingProperties.getDefaultFinalDeploymentEnvironment()
                                                    + "|contextPath=" + DocsApiPaths.normalized(contextPath))
                .getBytes(StandardCharsets.UTF_8));
    }

    @Scheduled(fixedDelayString = "${jeap.deploymentlog.docs-api.index-refresh-interval:PT5M}",
            initialDelayString = "${jeap.deploymentlog.docs-api.index-refresh-initial-delay:PT10S}")
    public void refreshScheduled() {
        if (!refreshEnabled || stopping || !refreshing.compareAndSet(false, true)) {
            return;
        }
        // Not on the scheduler's thread, which the documentation generation jobs share
        try {
            executor.execute(() -> {
                try {
                    // Held for half the interval at least: the other instances' next runs skip, one computes per
                    // interval
                    refresh(refreshInterval.dividedBy(2));
                } finally {
                    refreshing.set(false);
                }
            });
        } catch (TaskRejectedException _) {
            // The context is closing
            refreshing.set(false);
        }
    }

    /**
     * Computes and stores both indexes now, unless another instance is computing them.
     *
     * @return whether this instance computed them
     */
    boolean refresh(Duration lockAtLeastFor) {
        try {
            return lockingTaskExecutor.executeWithLock(this::refreshAll,
                    new LockConfiguration(Instant.now(), LOCK_NAME, lockAtMostFor,
                            lockAtLeastFor.compareTo(lockAtMostFor) > 0 ? lockAtMostFor : lockAtLeastFor))
                    .wasExecuted();
        } catch (VirtualMachineError e) {
            throw e;
        } catch (Throwable e) {
            if (stopping) {
                log.info("Refreshing the docs API indexes ended with the shutdown of the instance: {}", e.toString());
                return true;
            }
            errors.increment();
            log.error("Refreshing the docs API indexes failed; requests compute them once the stored ones are older "
                      + "than {}", maxAge, e);
            return true;
        }
    }

    private Void refreshAll() {
        String currentFingerprint = fingerprint();
        refresh(SYSTEM_INDEX, () -> computation.systemIndex(() -> stopping), currentFingerprint);
        if (!stopping) {
            refresh(JIRA_PROJECT_INDEX, () -> computation.jiraProjectIndex(() -> stopping), currentFingerprint);
        }
        return null;
    }

    // Each index on its own: one failing does not keep the other from being refreshed
    private void refresh(String index, Supplier<?> compute, String currentFingerprint) {
        Timer.Sample sample = Timer.start(meterRegistry);
        try {
            // The links carry the context path as in a request
            DocsApiEtagSupport.Serialized serialized = DocsApiPaths.withContextPath(contextPath,
                    () -> etagSupport.serialized(compute.get()));
            snapshotRepository.save(index,
                    new IndexSnapshot(currentFingerprint, serialized.entityTag(), serialized.body(), Instant.now()));
            sample.stop(Timer.builder("deploymentlog.docs-api.index-refresh")
                    .description("Duration of a background computation of a docs API index")
                    .tag("index", index)
                    .register(meterRegistry));
        } catch (DocsApiIndexComputation.RefreshStopped _) {
            log.info("Stopped refreshing the docs API index {}: the instance shuts down", index);
        } catch (RuntimeException e) {
            if (stopping) {
                // E.g. a single system took longer than the executor waits on close, and the data source closed
                log.info("Refreshing the docs API index {} ended with the shutdown of the instance: {}", index,
                        e.toString());
                return;
            }
            errors.increment();
            log.error("Refreshing the docs API index {} failed; requests compute it once the stored one is older "
                      + "than {}", index, maxAge, e);
        }
    }
}
