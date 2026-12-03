package ch.admin.bit.jeap.deploymentlog.mcp.tools;

import ch.admin.bit.jeap.deploymentlog.domain.Environment;
import ch.admin.bit.jeap.deploymentlog.domain.System;
import ch.admin.bit.jeap.deploymentlog.domain.SystemAlias;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * A system as listed by {@code get_systems}. Empty fields are left out of the result.
 *
 * @param name               name of the system, as accepted by the other tools
 * @param aliases            other names of the system, also accepted by the other tools (matched exactly)
 * @param deployedComponents number of components currently deployed per environment, in staging order; environments
 *                           without a deployed component of the system are left out
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record SystemOverview(String name,
                             List<String> aliases,
                             Map<String, Long> deployedComponents) {

    /**
     * @param environments        all environments, in staging order
     * @param countsByEnvironment number of deployed components of the system per environment id
     */
    static SystemOverview of(System system, List<Environment> environments, Map<UUID, Long> countsByEnvironment) {
        Map<String, Long> deployedComponents = new LinkedHashMap<>();
        for (Environment environment : environments) {
            Long count = countsByEnvironment.get(environment.getId());
            if (count != null && count > 0) {
                deployedComponents.put(environment.getName(), count);
            }
        }
        List<String> aliases = system.getAliases() == null ? List.of() :
                system.getAliases().stream().map(SystemAlias::getName).sorted().toList();
        return new SystemOverview(system.getName(), aliases, deployedComponents);
    }
}
