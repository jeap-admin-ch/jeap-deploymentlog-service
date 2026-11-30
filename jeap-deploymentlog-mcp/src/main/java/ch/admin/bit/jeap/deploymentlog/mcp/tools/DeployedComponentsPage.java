package ch.admin.bit.jeap.deploymentlog.mcp.tools;

import java.util.List;

/**
 * Result of {@code get_components}: one page of component deployment states.
 *
 * @param items      the entries of this page, ordered by system, component and environment staging order
 * @param total      number of entries matching the filters over all pages
 * @param offset     number of entries skipped before this page
 * @param limit      maximum number of entries per page
 * @param nextOffset offset of the next page, or {@code null} if this is the last page
 * @param source     where the data comes from
 */
public record DeployedComponentsPage(List<DeployedComponent> items,
                                     long total,
                                     long offset,
                                     int limit,
                                     Long nextOffset,
                                     Source source) {
}
