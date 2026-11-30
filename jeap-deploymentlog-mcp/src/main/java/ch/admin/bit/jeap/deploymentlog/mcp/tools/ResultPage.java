package ch.admin.bit.jeap.deploymentlog.mcp.tools;

import java.util.List;

/**
 * One page of a paginated tool result.
 *
 * @param items      the entries of this page, in the order defined by the tool
 * @param total      number of entries matching the filters over all pages
 * @param offset     number of entries skipped before this page
 * @param limit      maximum number of entries per page
 * @param nextOffset offset of the next page, or {@code null} if this is the last page
 * @param source     where the data comes from
 */
public record ResultPage<T>(List<T> items,
                            long total,
                            long offset,
                            int limit,
                            Long nextOffset,
                            Source source) {

    /**
     * There is no next page after an empty page, even if {@code total} says otherwise (entries removed while
     * paging), so a caller following {@code nextOffset} can never loop forever.
     */
    static <T> ResultPage<T> of(List<T> items, long total, long offset, int limit, Source source) {
        long end = offset + items.size();
        Long nextOffset = !items.isEmpty() && end < total ? end : null;
        return new ResultPage<>(items, total, offset, limit, nextOffset, source);
    }
}
