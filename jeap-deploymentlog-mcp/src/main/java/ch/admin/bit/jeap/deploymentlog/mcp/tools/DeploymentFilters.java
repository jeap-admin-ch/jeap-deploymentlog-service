package ch.admin.bit.jeap.deploymentlog.mcp.tools;

import ch.admin.bit.jeap.deploymentlog.domain.DeploymentState;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.ZonedDateTime;
import java.util.stream.Stream;

/**
 * The validated filters of {@code find_deployments}; {@code null} means "not filtered" (and is left out of the
 * result). As passed to the query, the names are still as given by the caller; as returned in the filters of a result
 * page, they are the stored names the query resolved them to.
 *
 * @param from inclusive lower bound of the start time
 * @param to   exclusive upper bound of the start time
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record DeploymentFilters(String systemName,
                                String componentName,
                                String environment,
                                String version,
                                String jiraIssue,
                                ZonedDateTime from,
                                ZonedDateTime to,
                                DeploymentState state) {

    @JsonIgnore
    boolean isEmpty() {
        return Stream.of(systemName, componentName, environment, version, jiraIssue, from, to, state)
                .allMatch(filter -> filter == null);
    }
}
