package ch.admin.bit.jeap.deploymentlog.domain;

import java.util.List;
import java.util.UUID;

public interface VersionDeploymentRepository {
    List<List<Deployment>> findLatestVersions(UUID componentId, int limit);

    /**
     * Every version of the component with its code deployments on the relevant stages, latest version first - the
     * version flows without the display limit of {@link #findLatestVersions(UUID, int)}. The deployments come with
     * their changelog, its Jira issue keys and their final deployment environments, all loaded in one query.
     */
    List<List<Deployment>> findAllVersions(UUID componentId);
    boolean existsForComponent(UUID componentId);
    void lockComponent(UUID componentId);
    List<StagingHistoryEntry> history(UUID componentId);
    List<VersionArrivalMetricValue> arrivalMetrics(String startEnvironment, String endEnvironment);
    List<StagingMetricValue> metrics(String startEnvironment, String endEnvironment);
}
