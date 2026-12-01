package ch.admin.bit.jeap.deploymentlog.mcp.tools;

import ch.admin.bit.jeap.db.tx.TransactionalReadReplica;
import ch.admin.bit.jeap.deploymentlog.domain.Deployment;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentSearchCriteria;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentService;
import ch.admin.bit.jeap.deploymentlog.domain.OffsetLimitPageRequest;
import ch.admin.bit.jeap.deploymentlog.domain.System;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;

/**
 * Read-only query behind {@code find_deployments}, on top of the deployment search of the REST read API. It
 * resolves the names like the other tools (system aliases, case-insensitive environments) and maps the deployments
 * within its read-replica transaction.
 */
@Component
@RequiredArgsConstructor
public class DeploymentHistoryQueries {

    /** Newest first; the external id makes the order unambiguous for deployments started at the same time. */
    static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("startedAt"), Sort.Order.asc("externalId"));

    private final NameResolver names;
    private final DeploymentService deploymentService;
    private final SourceProvider sources;

    @TransactionalReadReplica(timeoutString = QueryTimeouts.READ_TIMEOUT_SECONDS)
    public ResultPage<FoundDeployment> findDeployments(DeploymentFilters filters, long offset, int limit) {
        String environment = filters.environment() == null ? null : names.environment(filters.environment()).getName();
        System system = filters.systemName() == null ? null : names.system(filters.systemName());
        String component = componentName(filters.componentName(), system);
        DeploymentSearchCriteria criteria = new DeploymentSearchCriteria(filters.from(), filters.to(), environment,
                system == null ? null : system.getName(), component, filters.version(), null, filters.jiraIssue(),
                filters.state());

        Page<Deployment> page = deploymentService.searchDeployments(criteria, new OffsetLimitPageRequest(offset, limit, NEWEST_FIRST));
        return ResultPage.of(page.getContent().stream().map(FoundDeployment::of).toList(), page.getTotalElements(),
                offset, limit, sources.current());
    }

    private String componentName(String name, System system) {
        if (name == null) {
            return null;
        }
        return system != null ? names.component(system, name).getName() : names.componentName(name);
    }
}
