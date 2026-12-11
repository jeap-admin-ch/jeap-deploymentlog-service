package ch.admin.bit.jeap.deploymentlog.domain;

import java.util.UUID;

/**
 * A pipeline recorded a deployment: its start, an undeployment, or the final state of either. Published within the
 * recording transaction; listeners that call other systems act after the commit.
 *
 * @param deploymentId the recorded deployment or undeployment
 * @param type         what was recorded
 * @param finalState   the final state recorded, only for {@link Type#FINISHED}
 */
public record DeploymentRecordedEvent(UUID deploymentId, Type type, DeploymentState finalState) {

    public static DeploymentRecordedEvent started(UUID deploymentId) {
        return new DeploymentRecordedEvent(deploymentId, Type.STARTED, null);
    }

    public static DeploymentRecordedEvent undeploymentStarted(UUID deploymentId) {
        return new DeploymentRecordedEvent(deploymentId, Type.UNDEPLOYMENT_STARTED, null);
    }

    public static DeploymentRecordedEvent finished(UUID deploymentId, DeploymentState finalState) {
        return new DeploymentRecordedEvent(deploymentId, Type.FINISHED, finalState);
    }

    /**
     * Whether what is deployed changed: at once for an undeployment, and for a deployment once it has succeeded.
     */
    public boolean currentStateChanged() {
        return type == Type.UNDEPLOYMENT_STARTED || (type == Type.FINISHED && finalState == DeploymentState.SUCCESS);
    }

    public enum Type {
        STARTED,
        UNDEPLOYMENT_STARTED,
        FINISHED
    }
}
