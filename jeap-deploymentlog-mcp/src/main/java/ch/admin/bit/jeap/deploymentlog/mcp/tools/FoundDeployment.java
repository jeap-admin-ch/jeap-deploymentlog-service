package ch.admin.bit.jeap.deploymentlog.mcp.tools;

import ch.admin.bit.jeap.deploymentlog.domain.Changelog;
import ch.admin.bit.jeap.deploymentlog.domain.Deployment;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentSequence;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentState;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentType;

import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.List;

/**
 * A recorded deployment (or undeployment), as found by {@code find_deployments}.
 *
 * @param deploymentId      id under which the deployment was recorded, as given by the deployment pipeline
 * @param state             STARTED (still running), SUCCESS, FAILURE or CANCELLED
 * @param undeployment      whether this entry removed the component from the environment
 * @param deploymentTypes   what was deployed, e.g. CODE and/or CONFIG
 * @param startedAt         when the deployment started
 * @param endedAt           when it ended, {@code null} while it is running
 * @param startedBy         who (or which technical user) started it
 * @param jiraIssueKeys     the Jira issues of its changelog
 * @param comparedToVersion the version the changelog was computed against
 */
public record FoundDeployment(String deploymentId,
                              String systemName,
                              String componentName,
                              String environment,
                              String version,
                              DeploymentState state,
                              boolean undeployment,
                              List<DeploymentType> deploymentTypes,
                              OffsetDateTime startedAt,
                              OffsetDateTime endedAt,
                              String startedBy,
                              List<String> jiraIssueKeys,
                              String comparedToVersion) {

    static FoundDeployment of(Deployment deployment) {
        Changelog changelog = deployment.getChangelog();
        return new FoundDeployment(
                deployment.getExternalId(),
                deployment.getComponentVersion().getComponent().getSystem().getName(),
                deployment.getComponentVersion().getComponent().getName(),
                deployment.getEnvironment().getName(),
                deployment.getComponentVersion().getVersionName(),
                deployment.getState(),
                deployment.getSequence() == DeploymentSequence.UNDEPLOYED,
                deployment.getDeploymentTypes() == null ? List.of() : deployment.getDeploymentTypes().stream().sorted().toList(),
                toOffsetDateTime(deployment.getStartedAt()),
                toOffsetDateTime(deployment.getEndedAt()),
                deployment.getStartedBy(),
                changelog == null || changelog.getJiraIssueKeys() == null ? List.of() : changelog.getJiraIssueKeys().stream().sorted().toList(),
                changelog == null ? null : changelog.getComparedToVersion());
    }

    private static OffsetDateTime toOffsetDateTime(ZonedDateTime value) {
        return value == null ? null : value.toOffsetDateTime();
    }
}
