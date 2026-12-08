package ch.admin.bit.jeap.deploymentlog.web.api.docs;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class DocsApiIndexesTest {

    private static final Duration INTERVAL = Duration.ofMinutes(5);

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
