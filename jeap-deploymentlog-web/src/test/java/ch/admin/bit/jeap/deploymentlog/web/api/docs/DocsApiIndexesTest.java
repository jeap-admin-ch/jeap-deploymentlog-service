package ch.admin.bit.jeap.deploymentlog.web.api.docs;

import ch.admin.bit.jeap.deploymentlog.domain.DocsIndexSnapshotRepository;
import ch.admin.bit.jeap.deploymentlog.domain.StagingProperties;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.core.SimpleLock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Optional;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class DocsApiIndexesTest {

    private static final Duration INTERVAL = Duration.ofMinutes(5);
    private static final String ERRORS = "deploymentlog.docs-api.index-refresh.error";

    private final DocsApiIndexComputation computation = mock(DocsApiIndexComputation.class);
    private final DocsIndexSnapshotRepository snapshotRepository = mock(DocsIndexSnapshotRepository.class);
    private final LockProvider lockProvider = mock(LockProvider.class);
    private final SimpleLock lock = mock(SimpleLock.class);
    private final DocsApiEtagSupport etagSupport = mock(DocsApiEtagSupport.class);
    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    private DocsApiIndexes indexes;

    @BeforeEach
    void createIndexes() {
        DeploymentDigests digests = mock(DeploymentDigests.class);
        when(digests.fingerprint()).thenReturn("digests");
        when(lockProvider.lock(any())).thenReturn(Optional.of(lock));
        indexes = new DocsApiIndexes(computation, mock(DocsApiReader.class), mock(DocsApiIndexCache.class),
                etagSupport, snapshotRepository, digests, mock(StagingProperties.class), lockProvider,
                meterRegistry, true, INTERVAL, Duration.ofMinutes(20), "", 600);
    }

    /**
     * The shutdown as on prod: the refresh is still computing the systems index when the context closes. It stops
     * before the next system, so its transaction and its lock end while the data source is still open.
     */
    @Test
    void aShutdownDuringTheRefresh_stopsIt_releasesTheLock_andIsNoError() {
        when(computation.systemIndex(any())).thenAnswer(invocation -> {
            indexes.stop();
            BooleanSupplier stopRequested = invocation.getArgument(0);
            assertThat(stopRequested.getAsBoolean()).isTrue();
            throw new DocsApiIndexComputation.RefreshStopped();
        });

        assertThat(indexes.refresh(Duration.ZERO)).isTrue();

        verify(computation, never()).jiraProjectIndex(any());
        verify(snapshotRepository, never()).save(any(), any());
        verify(lock).unlock();
        assertThat(meterRegistry.counter(ERRORS).count()).isZero();
    }

    /**
     * A single system that takes longer than the executor waits on close: the data source closes under it.
     */
    @Test
    void aFailureAfterTheShutdownBegan_isNoError() {
        when(computation.systemIndex(any())).thenAnswer(_ -> {
            indexes.stop();
            throw new IllegalStateException("EntityManagerFactory is closed");
        });

        indexes.refresh(Duration.ZERO);

        verify(computation, never()).jiraProjectIndex(any());
        assertThat(meterRegistry.counter(ERRORS).count()).isZero();
    }

    @Test
    void aFailureWhileRunning_isAnError() {
        when(computation.systemIndex(any())).thenThrow(new IllegalStateException("broken"));
        when(etagSupport.serialized(any())).thenReturn(new DocsApiEtagSupport.Serialized("sha256:1", new byte[0]));

        indexes.refresh(Duration.ZERO);

        // The other index is refreshed all the same
        verify(snapshotRepository).save(any(), any());
        assertThat(meterRegistry.counter(ERRORS).count()).isEqualTo(1);
    }

    @Test
    void afterTheStop_noRefreshStarts() {
        indexes.stop();

        indexes.refreshScheduled();

        verifyNoInteractions(lockProvider, computation);
    }

    @Test
    void theRefreshLock_outlivesTheLongestRefresh() {
        // Two indexes, each attempted twice, each up to the timeout, plus a margin
        assertThat(DocsApiIndexes.lockAtMostFor(600, INTERVAL)).isEqualTo(Duration.ofMinutes(45));
        assertThat(DocsApiIndexes.lockAtMostFor(3600, INTERVAL)).isEqualTo(Duration.ofMinutes(4 * 60 + 5));
    }

    @Test
    void theRefreshLock_isHeldForAtLeastHalfAnHour() {
        assertThat(DocsApiIndexes.lockAtMostFor(60, INTERVAL)).isEqualTo(Duration.ofMinutes(30));
    }

    @Test
    void theRefreshLock_coversALongInterval_whoseHalfARefreshHoldsItForAtLeast() {
        // A refresh holds the lock for half the interval at least, which ShedLock rejects beyond the lock's lifetime
        assertThat(DocsApiIndexes.lockAtMostFor(600, Duration.ofHours(3))).isEqualTo(Duration.ofHours(3));
    }
}
