package ch.admin.bit.jeap.deploymentlog.mcp.tools;

import ch.admin.bit.jeap.deploymentlog.domain.Deployment;
import ch.admin.bit.jeap.deploymentlog.domain.EnvironmentComponentVersionState;

import java.time.OffsetDateTime;
import java.time.ZonedDateTime;

/**
 * The current deployment state of a component on an environment.
 *
 * @param systemName    name of the system the component belongs to
 * @param componentName name of the component
 * @param environment   name of the environment (stage)
 * @param status        whether a version is deployed
 * @param version       the deployed version, set if {@code status} is {@link DeploymentStatus#DEPLOYED}
 * @param deployedAt    when the deployment of {@code version} completed, set if deployed
 * @param undeployedAt  when the component was undeployed, set if {@code status} is {@link DeploymentStatus#UNDEPLOYED}
 * @param deploymentId  id of the deployment (or undeployment) the state comes from, as given by the deployment pipeline
 */
public record DeployedComponent(String systemName,
                                String componentName,
                                String environment,
                                DeploymentStatus status,
                                String version,
                                OffsetDateTime deployedAt,
                                OffsetDateTime undeployedAt,
                                String deploymentId) {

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
                undeployed ? toOffsetDateTime(deployment.getStartedAt()) : null,
                deployment.getExternalId());
    }

    static DeployedComponent notDeployed(String systemName, String componentName, String environment) {
        return new DeployedComponent(systemName, componentName, environment, DeploymentStatus.NOT_DEPLOYED,
                null, null, null, null);
    }

    private static OffsetDateTime toOffsetDateTime(ZonedDateTime value) {
        return value == null ? null : value.toOffsetDateTime();
    }
}
