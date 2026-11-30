package ch.admin.bit.jeap.deploymentlog.mcp.tools;

/**
 * Transaction timeout of the tool queries. The transaction timeout becomes the statement timeout of the queries,
 * so the database cancels a slow query itself. Otherwise the query would keep running, and keep its connection
 * from the pool, after the MCP starter has given up on the tool call at its deadline. Keep it below the tool
 * timeouts ({@code jeap.mcp.tools.<name>.timeout}).
 */
final class QueryTimeouts {

    static final String PROPERTY = "jeap.deploymentlog.mcp.query-timeout-seconds";
    static final String DEFAULT_SECONDS = "4";
    static final String READ_TIMEOUT_SECONDS = "${" + PROPERTY + ":" + DEFAULT_SECONDS + "}";

    private QueryTimeouts() {
    }
}
