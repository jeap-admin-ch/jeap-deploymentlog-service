package ch.admin.bit.jeap.deploymentlog.domain;

import java.time.ZonedDateTime;

/**
 * Filters of the deployment search, combined with AND; {@code null} means "not filtered". Names are matched exactly.
 *
 * @param from        inclusive lower bound of {@code startedAt}
 * @param to          exclusive upper bound of {@code startedAt}
 * @param jiraProject normalized Jira project key; matches deployments with at least one issue of the project
 * @param jiraIssue   normalized Jira issue key, compared with the stored (normalized) keys
 * @param state       state of the deployment
 */
public record DeploymentSearchCriteria(
        ZonedDateTime from,
        ZonedDateTime to,
        String environment,
        String system,
        String component,
        String version,
        String jiraProject,
        String jiraIssue,
        DeploymentState state) {

    /**
     * Criteria without a state filter.
     */
    public DeploymentSearchCriteria(ZonedDateTime from, ZonedDateTime to, String environment, String system,
                                    String component, String version, String jiraProject, String jiraIssue) {
        this(from, to, environment, system, component, version, jiraProject, jiraIssue, null);
    }
}
