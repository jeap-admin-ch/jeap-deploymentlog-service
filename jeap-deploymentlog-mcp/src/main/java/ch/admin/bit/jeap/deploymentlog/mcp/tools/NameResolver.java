package ch.admin.bit.jeap.deploymentlog.mcp.tools;

import ch.admin.bit.jeap.deploymentlog.domain.Component;
import ch.admin.bit.jeap.deploymentlog.domain.ComponentRepository;
import ch.admin.bit.jeap.deploymentlog.domain.Environment;
import ch.admin.bit.jeap.deploymentlog.domain.EnvironmentRepository;
import ch.admin.bit.jeap.deploymentlog.domain.System;
import ch.admin.bit.jeap.deploymentlog.domain.SystemService;
import ch.admin.bit.jeap.deploymentlog.domain.exception.AmbiguousSystemNameException;
import ch.admin.bit.jeap.deploymentlog.domain.exception.SystemNotFoundException;
import ch.admin.bit.jeap.mcp.McpToolException;
import lombok.RequiredArgsConstructor;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

import static ch.admin.bit.jeap.deploymentlog.mcp.tools.ToolErrorCodes.*;

/**
 * Resolves the names passed by an agent to the stored systems, components and environments, the same way for
 * every tool. Unknown or ambiguous names are reported as {@link McpToolException}s whose messages let the agent
 * correct its call.
 * <p>
 * Call it within the read-replica transaction of the calling query: the components of a system and the system of a
 * component are loaded lazily.
 */
@org.springframework.stereotype.Component
@RequiredArgsConstructor
public class NameResolver {

    /** Maximum number of names listed in an error message to let the caller correct a parameter. */
    static final int MAX_LISTED_NAMES = 50;

    /** The order in which environments are listed to the agent: by staging order, then by name. */
    static final Comparator<Environment> STAGING_ORDER = Comparator.comparingInt(Environment::getStagingOrder)
            .thenComparing(Environment::getName);

    private final SystemService systemService;
    private final EnvironmentRepository environmentRepository;
    private final ComponentRepository componentRepository;

    /**
     * Environment names are matched exactly first, then case-insensitively if that is unambiguous.
     */
    public Environment environment(String name) {
        List<Environment> environments = StreamSupport.stream(environmentRepository.findAll().spliterator(), false).toList();
        return environments.stream()
                .filter(environment -> environment.getName().equals(name))
                .findFirst()
                .or(() -> uniqueIgnoringCase(environments, name))
                .orElseThrow(() -> new McpToolException(ENVIRONMENT_NOT_FOUND,
                        "No environment named '%s'. Known environments: %s.".formatted(name, listed(environments.stream()
                                .sorted(STAGING_ORDER)
                                .map(Environment::getName)))));
    }

    /**
     * System names are matched exactly first, then case-insensitively if that is unambiguous, aliases exactly (see
     * {@link SystemService#retrieveSystemByName}).
     */
    public System system(String name) {
        try {
            return systemService.retrieveSystemByName(name);
        } catch (SystemNotFoundException e) {
            throw new McpToolException(SYSTEM_NOT_FOUND, ("No system named '%s'. System names are matched "
                    + "case-insensitively, aliases exactly. get_systems lists the systems with their aliases.").formatted(name));
        } catch (AmbiguousSystemNameException e) {
            throw new McpToolException(AMBIGUOUS_SYSTEM_NAME, ("The system name '%s' matches several systems ignoring "
                    + "case and none exactly: %s. Pass the exact name of one of them.")
                    .formatted(name, listed(e.getCandidates().stream())));
        }
    }

    /**
     * The component with exactly this name in the system.
     */
    public Component component(System system, String name) {
        return system.getComponents().stream()
                .filter(component -> component.getName().equals(name))
                .findFirst()
                .orElseThrow(() -> new McpToolException(COMPONENT_NOT_FOUND,
                        "System '%s' has no component named '%s' (component names are case-sensitive). Its components: %s."
                                .formatted(system.getName(), name, listed(system.getComponents().stream()
                                        .map(Component::getName).sorted()))));
    }

    /**
     * The only component with exactly this name in any system.
     */
    public Component component(String name) {
        List<Component> components = componentRepository.findByName(name);
        if (components.isEmpty()) {
            throw new McpToolException(COMPONENT_NOT_FOUND, ("No component named '%s' (component names are "
                    + "case-sensitive). Pass systemName to see the components of a system, or call get_components with "
                    + "the systemName to list them; get_systems lists the systems.").formatted(name));
        }
        if (components.size() > 1) {
            throw new McpToolException(AMBIGUOUS_COMPONENT, "A component named '%s' exists in several systems: %s. Pass systemName to choose one."
                    .formatted(name, listed(components.stream().map(component -> component.getSystem().getName()).sorted())));
        }
        return components.getFirst();
    }

    /**
     * The name of a component that exists in at least one system. Unlike {@link #component(String)}, a name used in
     * several systems is fine, e.g. for a search over all of them.
     */
    public String componentName(String name) {
        if (componentRepository.findByName(name).isEmpty()) {
            throw new McpToolException(COMPONENT_NOT_FOUND, ("No component named '%s' (component names are "
                    + "case-sensitive). Pass systemName to see the components of a system; get_systems lists the "
                    + "systems.").formatted(name));
        }
        return name;
    }

    private static Optional<Environment> uniqueIgnoringCase(List<Environment> environments, String name) {
        List<Environment> matches = environments.stream()
                .filter(environment -> environment.getName().equalsIgnoreCase(name))
                .toList();
        return matches.size() == 1 ? Optional.of(matches.getFirst()) : Optional.empty();
    }

    static String listed(Stream<String> names) {
        List<String> all = names.toList();
        if (all.isEmpty()) {
            return "none";
        }
        if (all.size() <= MAX_LISTED_NAMES) {
            return String.join(", ", all);
        }
        return String.join(", ", all.subList(0, MAX_LISTED_NAMES)) + " and " + (all.size() - MAX_LISTED_NAMES) + " more";
    }
}
