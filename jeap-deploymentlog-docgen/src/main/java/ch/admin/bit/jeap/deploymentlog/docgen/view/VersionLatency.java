package ch.admin.bit.jeap.deploymentlog.docgen.view;

import ch.admin.bit.jeap.deploymentlog.domain.DeploymentState;
import ch.admin.bit.jeap.deploymentlog.domain.StagingHistoryEntry;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.Comparator;
import java.util.List;

/**
 * The latency of a version: from its first successful deployment on the start stage of the version flows to its first
 * successful deployment on the end stage.
 */
public final class VersionLatency {

    private VersionLatency() {
    }

    /**
     * @return the latency, null if the version has not reached both stages successfully, or reached the end first
     */
    public static Duration of(List<StagingHistoryEntry> history, String version, String startStage, String endStage) {
        ZonedDateTime start = firstSuccess(history, version, startStage);
        ZonedDateTime end = firstSuccess(history, version, endStage);
        if (start == null || end == null || end.isBefore(start)) {
            return null;
        }
        return Duration.between(start, end);
    }

    private static ZonedDateTime firstSuccess(List<StagingHistoryEntry> history, String version, String environment) {
        return history.stream().filter(d -> d.state() == DeploymentState.SUCCESS && !d.undeployment())
                .filter(d -> d.version().equals(version) && d.environment().equals(environment))
                .map(StagingHistoryEntry::startedAt).min(Comparator.naturalOrder()).orElse(null);
    }
}
