package ch.admin.bit.jeap.deploymentlog.mcp.tools;

import ch.admin.bit.jeap.deploymentlog.domain.DeploymentState;

import java.time.ZonedDateTime;
import java.util.stream.Stream;

/**
 * The validated filters of {@code find_deployments}; {@code null} means "not filtered". Names are still as given by
 * the caller and are resolved to the stored names by the query.
 *
 * @param from inclusive lower bound of the start time
 * @param to   exclusive upper bound of the start time
 */
record DeploymentFilters(String systemName,
                         String componentName,
                         String environment,
                         String version,
                         String jiraIssue,
                         ZonedDateTime from,
                         ZonedDateTime to,
                         DeploymentState state) {

    boolean isEmpty() {
        return Stream.of(systemName, componentName, environment, version, jiraIssue, from, to, state)
                .allMatch(filter -> filter == null);
    }
}
