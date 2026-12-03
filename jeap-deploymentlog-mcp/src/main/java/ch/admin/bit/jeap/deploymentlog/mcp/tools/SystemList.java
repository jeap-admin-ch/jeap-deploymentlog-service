package ch.admin.bit.jeap.deploymentlog.mcp.tools;

import java.util.List;

/**
 * Result of {@code get_systems}: all systems, not paginated.
 *
 * @param items  the systems, ordered by name (case-insensitive)
 * @param total  number of systems
 * @param source where the data comes from
 */
public record SystemList(List<SystemOverview> items,
                         int total,
                         Source source) {

    static SystemList of(List<SystemOverview> items, Source source) {
        return new SystemList(items, items.size(), source);
    }
}
