package ch.admin.bit.jeap.deploymentlog.docgen.view;

import ch.admin.bit.jeap.deploymentlog.domain.Deployment;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentState;

import java.util.Comparator;
import java.util.List;

/**
 * How far the code of a Jira issue got: the highest stage it was deployed to successfully, a higher stage a deployment
 * of it failed on, and whether it reached production.
 *
 * @param reached              the highest stage with a successful code deployment, null if there is none
 * @param failedHigher         the highest stage above {@code reached} with a failed code deployment, null if none
 * @param deployedToProduction whether a code deployment succeeded on a productive stage
 */
public record JiraIssueDeploymentStatus(String reached, String failedHigher, boolean deployedToProduction) {

    private static final Comparator<Deployment> BY_STAGE = Comparator
            .comparingInt((Deployment deployment) -> deployment.getEnvironment().getStagingOrder())
            .thenComparing(deployment -> deployment.getEnvironment().getName());
    private static final Comparator<Deployment> BY_STAGE_THEN_START = BY_STAGE.thenComparing(Deployment::getStartedAt);

    /**
     * @param codeDeployments the code deployments referencing the issue
     */
    public static JiraIssueDeploymentStatus of(List<Deployment> codeDeployments) {
        Deployment highestSuccess = null;
        Deployment highestFailure = null;
        boolean deployedToProduction = false;
        for (Deployment deployment : codeDeployments) {
            if (deployment.getState() == DeploymentState.SUCCESS) {
                deployedToProduction |= deployment.getEnvironment().isProductive();
                if (highestSuccess == null || BY_STAGE_THEN_START.compare(deployment, highestSuccess) > 0) {
                    highestSuccess = deployment;
                }
            } else if (deployment.getState() == DeploymentState.FAILURE
                       && (highestFailure == null || BY_STAGE.compare(deployment, highestFailure) > 0)) {
                highestFailure = deployment;
            }
        }
        String reached = highestSuccess == null ? null : highestSuccess.getEnvironment().getName();
        boolean failedAboveReached = highestFailure != null && (highestSuccess == null
                || highestFailure.getEnvironment().getStagingOrder() > highestSuccess.getEnvironment().getStagingOrder());
        String failedHigher = failedAboveReached ? highestFailure.getEnvironment().getName() : null;
        return new JiraIssueDeploymentStatus(reached, failedHigher, deployedToProduction);
    }
}
