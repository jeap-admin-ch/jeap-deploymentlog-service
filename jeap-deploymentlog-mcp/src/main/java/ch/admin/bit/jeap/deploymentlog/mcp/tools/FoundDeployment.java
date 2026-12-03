package ch.admin.bit.jeap.deploymentlog.mcp.tools;

import ch.admin.bit.jeap.deploymentlog.domain.Changelog;
import ch.admin.bit.jeap.deploymentlog.domain.Deployment;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentSequence;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentState;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentType;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.List;

/**
 * A recorded deployment (or undeployment), as found by {@code find_deployments}.
 *
 * @param deploymentId      id under which the deployment was recorded, as given by the deployment pipeline; the only
 *                          field that tells two deployments of the same version to the same environment apart
 * @param state             STARTED (still running), SUCCESS, FAILURE or CANCELLED
 * @param undeployment      whether this entry removed the component from the environment
 * @param deploymentTypes   what was deployed, e.g. CODE and/or CONFIG
 * @param startedAt         when the deployment started
 * @param endedAt           when it ended, {@code null} (left out of the result) while it is running
 * @param startedBy         who (or which technical user) started it
 * @param jiraIssueKeys     the Jira issues of its changelog
 * @param comparedToVersion the version the changelog was computed against
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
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

    /**
     * This entry without the fields the filters of its page fix (system, component, environment, version, state),
     * as the page gives them once. A component filter without a system filter can match several systems, so the
     * system is then kept.
     */
    FoundDeployment withoutFilteredFields(DeploymentFilters filters) {
        return new FoundDeployment(deploymentId,
                filters.systemName() == null ? systemName : null,
                filters.componentName() == null ? componentName : null,
                filters.environment() == null ? environment : null,
                filters.version() == null ? version : null,
                filters.state() == null ? state : null,
                undeployment, deploymentTypes, startedAt, endedAt, startedBy, jiraIssueKeys, comparedToVersion);
    }

    private static OffsetDateTime toOffsetDateTime(ZonedDateTime value) {
        return value == null ? null : value.toOffsetDateTime();
    }
}
