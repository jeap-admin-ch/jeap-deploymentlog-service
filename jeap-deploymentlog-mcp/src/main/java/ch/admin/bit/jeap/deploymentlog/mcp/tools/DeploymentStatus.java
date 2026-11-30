package ch.admin.bit.jeap.deploymentlog.mcp.tools;

/**
 * Deployment state of a component on an environment, as far as the Deployment Log knows it.
 */
public enum DeploymentStatus {
    /**
     * A version of the component is deployed on the environment.
     */
    DEPLOYED,
    /**
     * The component has been undeployed from the environment; no version is deployed there anymore.
     */
    UNDEPLOYED,
    /**
     * The Deployment Log has no successful code deployment of the component on the environment. Also reported once
     * the record of an old undeployment has been removed by the housekeeping.
     */
    NOT_DEPLOYED
}
