package ch.admin.bit.jeap.deploymentlog.mcp.tools;

import java.time.OffsetDateTime;

/**
 * Result of {@code get_deployed_version}: the current deployment state of one component on one environment.
 * See {@link DeployedComponent} for the fields.
 */
public record DeployedVersion(String systemName,
                              String componentName,
                              String environment,
                              DeploymentStatus status,
                              String version,
                              OffsetDateTime deployedAt,
                              OffsetDateTime undeployedAt,
                              String deploymentId,
                              Source source) {

    static DeployedVersion of(DeployedComponent component, Source source) {
        return new DeployedVersion(component.systemName(), component.componentName(), component.environment(),
                component.status(), component.version(), component.deployedAt(), component.undeployedAt(),
                component.deploymentId(), source);
    }
}
