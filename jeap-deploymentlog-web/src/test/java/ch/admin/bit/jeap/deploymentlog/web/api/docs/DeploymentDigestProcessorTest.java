package ch.admin.bit.jeap.deploymentlog.web.api.docs;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import net.javacrumbs.shedlock.core.LockConfiguration;
import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.core.SimpleLock;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DeploymentDigestProcessorTest {

    private static final Duration RETRY_DELAY = Duration.ofMillis(10);

    @Test
    void requestsWhileAnotherInstanceHoldsTheLock_leaveASingleThreadPollingIt() {
        AtomicInteger lockAttempts = new AtomicInteger();
        AtomicBoolean heldElsewhere = new AtomicBoolean(true);
        Set<Thread> pollingThreads = ConcurrentHashMap.newKeySet();
        LockProvider lockProvider = (LockConfiguration configuration) -> {
            if (heldElsewhere.get()) {
                pollingThreads.add(Thread.currentThread());
                lockAttempts.incrementAndGet();
                return Optional.empty();
            }
            return Optional.of(mock(SimpleLock.class));
        };
        DeploymentDigests digests = mock(DeploymentDigests.class);
        when(digests.computesTheDigests()).thenReturn(true);
        DeploymentDigestProcessor processor =
                new DeploymentDigestProcessor(digests, lockProvider, new SimpleMeterRegistry(), false, RETRY_DELAY);

        for (int request = 0; request < 50; request++) {
            processor.requestProcessing();
        }
        // It keeps polling while the lock is taken, always on the same thread
        await().atMost(Duration.ofSeconds(10)).until(() -> lockAttempts.get() >= 20);
        assertThat(pollingThreads).hasSize(1);

        // Once the lock is free, it runs, and the thread ends
        heldElsewhere.set(false);
        await().atMost(Duration.ofSeconds(10)).until(() -> pollingThreads.iterator().next().getState() == Thread.State.TERMINATED);
        assertThat(pollingThreads).hasSize(1);
    }
}
