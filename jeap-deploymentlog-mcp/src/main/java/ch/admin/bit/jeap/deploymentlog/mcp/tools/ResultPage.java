package ch.admin.bit.jeap.deploymentlog.mcp.tools;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * One page of a paginated tool result.
 *
 * @param filters    the filters the page was selected with, with the stored names (e.g. the system name for an alias);
 *                   the fields they fix are left out of the entries
 * @param items      the entries of this page, in the order defined by the tool
 * @param total      number of entries matching the filters over all pages
 * @param offset     number of entries skipped before this page
 * @param limit      maximum number of entries per page
 * @param nextOffset offset of the next page, or {@code null} (left out of the result) if this is the last page
 * @param source     where the data comes from
 * @param <T>        type of the entries
 * @param <F>        type of the filters
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ResultPage<T, F>(F filters,
                               List<T> items,
                               long total,
                               long offset,
                               int limit,
                               Long nextOffset,
                               Source source) {

    /**
     * There is no next page after an empty page, even if {@code total} says otherwise (entries removed while
     * paging), so a caller following {@code nextOffset} can never loop forever.
     */
    static <T, F> ResultPage<T, F> of(F filters, List<T> items, long total, long offset, int limit, Source source) {
        long end = offset + items.size();
        Long nextOffset = !items.isEmpty() && end < total ? end : null;
        return new ResultPage<>(filters, items, total, offset, limit, nextOffset, source);
    }
}
