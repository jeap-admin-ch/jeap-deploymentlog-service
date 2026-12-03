package ch.admin.bit.jeap.deploymentlog.mcp.tools;

import ch.admin.bit.jeap.deploymentlog.domain.Deployment;
import ch.admin.bit.jeap.deploymentlog.domain.EnvironmentComponentVersionState;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.OffsetDateTime;
import java.time.ZonedDateTime;

/**
 * The current deployment state of a component on an environment. Fields without a value are left out of the result.
 * <p>
 * The id of the deployment the state comes from is not part of it: no tool takes it, and {@code find_deployments}
 * finds the deployment by component, environment and version.
 *
 * @param systemName    name of the system the component belongs to
 * @param componentName name of the component
 * @param environment   name of the environment (stage)
 * @param status        whether a version is deployed
 * @param version       the deployed version, set if {@code status} is {@link DeploymentStatus#DEPLOYED}
 * @param deployedAt    when the deployment of {@code version} completed, set if deployed
 * @param undeployedAt  when the component was undeployed, set if {@code status} is {@link DeploymentStatus#UNDEPLOYED}
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record DeployedComponent(String systemName,
                                String componentName,
                                String environment,
                                DeploymentStatus status,
                                String version,
                                OffsetDateTime deployedAt,
                                OffsetDateTime undeployedAt) {

    static DeployedComponent of(EnvironmentComponentVersionState state) {
        Deployment deployment = state.getDeployment();
        boolean undeployed = state.isUndeployed();
        return new DeployedComponent(
                state.getComponent().getSystem().getName(),
                state.getComponent().getName(),
                state.getEnvironment().getName(),
                undeployed ? DeploymentStatus.UNDEPLOYED : DeploymentStatus.DEPLOYED,
                undeployed ? null : state.getComponentVersion().getVersionName(),
                undeployed ? null : toOffsetDateTime(deployment.getEndedAt()),
                undeployed ? toOffsetDateTime(deployment.getStartedAt()) : null);
    }

    static DeployedComponent notDeployed(String systemName, String componentName, String environment) {
        return new DeployedComponent(systemName, componentName, environment, DeploymentStatus.NOT_DEPLOYED,
                null, null, null);
    }

    /**
     * This entry without the fields the filters of its page fix, as the page gives them once.
     */
    DeployedComponent withoutFilteredFields(ComponentFilters filters) {
        return new DeployedComponent(
                filters.systemName() == null ? systemName : null,
                componentName,
                filters.environment() == null ? environment : null,
                status, version, deployedAt, undeployedAt);
    }

    private static OffsetDateTime toOffsetDateTime(ZonedDateTime value) {
        return value == null ? null : value.toOffsetDateTime();
    }
}
