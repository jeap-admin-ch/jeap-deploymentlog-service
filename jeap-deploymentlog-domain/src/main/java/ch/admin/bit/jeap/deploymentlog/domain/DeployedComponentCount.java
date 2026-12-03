package ch.admin.bit.jeap.deploymentlog.domain;

import java.util.UUID;

/**
 * The number of components of a system currently deployed on an environment, see
 * {@link EnvironmentComponentVersionStateRepository#countDeployedComponentsPerSystemAndEnvironment()}.
 */
public interface DeployedComponentCount {

    UUID getSystemId();

    UUID getEnvironmentId();

    long getComponentCount();
}
