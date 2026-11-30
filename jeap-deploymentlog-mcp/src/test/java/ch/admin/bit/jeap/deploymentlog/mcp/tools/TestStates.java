package ch.admin.bit.jeap.deploymentlog.mcp.tools;

import ch.admin.bit.jeap.deploymentlog.domain.*;

import java.time.ZonedDateTime;

/**
 * Snapshot rows as the persistence returns them, built from real domain objects.
 */
final class TestStates {

    private TestStates() {
    }

    static EnvironmentComponentVersionState deployed(Component component, Environment environment, String version,
                                                     String deploymentId, ZonedDateTime endedAt) {
        Deployment deployment = deployment(component, environment, version, deploymentId, endedAt.minusMinutes(5), DeploymentSequence.NEW);
        deployment.success(endedAt, "ok");
        return EnvironmentComponentVersionState.fromDeployment(deployment);
    }

    static EnvironmentComponentVersionState undeployed(Component component, Environment environment,
                                                       String undeploymentId, ZonedDateTime undeployedAt) {
        Deployment undeployment = deployment(component, environment, "1.0.0", undeploymentId, undeployedAt, DeploymentSequence.UNDEPLOYED);
        undeployment.success(undeployedAt.plusMinutes(1), "ok");
        return EnvironmentComponentVersionState.fromDeployment(undeployment);
    }

    private static Deployment deployment(Component component, Environment environment, String version, String externalId,
                                         ZonedDateTime startedAt, DeploymentSequence sequence) {
        ComponentVersion componentVersion = ComponentVersion.builder()
                .versionName(version)
                .taggedAt(startedAt)
                .committedAt(startedAt)
                .versionControlUrl("https://git.example/" + component.getName())
                .commitRef("abc123")
                .publishedVersion(false)
                .component(component)
                .deploymentUnit(DeploymentUnit.builder()
                        .artifactRepositoryUrl("http://url")
                        .coordinates("org:" + component.getName() + ":" + version)
                        .type(DeploymentUnitType.DOCKER_IMAGE)
                        .build())
                .build();
        return Deployment.builder()
                .externalId(externalId)
                .startedAt(startedAt)
                .startedBy("user")
                .environment(environment)
                .target(new DeploymentTarget("cf", "http://localhost/cf", "details"))
                .componentVersion(componentVersion)
                .sequence(sequence)
                .build();
    }
}
