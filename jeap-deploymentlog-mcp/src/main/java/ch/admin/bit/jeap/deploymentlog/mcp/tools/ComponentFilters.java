package ch.admin.bit.jeap.deploymentlog.mcp.tools;

import ch.admin.bit.jeap.deploymentlog.domain.Environment;
import ch.admin.bit.jeap.deploymentlog.domain.System;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The filters of a {@code get_components} page, with the stored names.
 *
 * @param systemName        the system whose components are listed
 * @param environment       the only environment listed, or {@code null} (left out) for all environments
 * @param includeUndeployed {@code true} if undeployed components are listed as well, otherwise {@code null} (left out)
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ComponentFilters(String systemName,
                               String environment,
                               Boolean includeUndeployed) {

    static ComponentFilters of(System system, Environment environment, boolean includeUndeployed) {
        return new ComponentFilters(system.getName(), environment == null ? null : environment.getName(),
                includeUndeployed ? Boolean.TRUE : null);
    }
}
