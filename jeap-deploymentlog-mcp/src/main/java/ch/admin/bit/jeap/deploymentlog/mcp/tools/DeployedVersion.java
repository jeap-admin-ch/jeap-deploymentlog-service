package ch.admin.bit.jeap.deploymentlog.mcp.tools;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.OffsetDateTime;

/**
 * Result of {@code get_deployed_version}: the current deployment state of one component on one environment.
 * See {@link DeployedComponent} for the fields.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record DeployedVersion(String systemName,
                              String componentName,
                              String environment,
                              DeploymentStatus status,
                              String version,
                              OffsetDateTime deployedAt,
                              OffsetDateTime undeployedAt,
                              Source source) {

    static DeployedVersion of(DeployedComponent component, Source source) {
        return new DeployedVersion(component.systemName(), component.componentName(), component.environment(),
                component.status(), component.version(), component.deployedAt(), component.undeployedAt(), source);
    }
}
