package ch.admin.bit.jeap.deploymentlog.mcp.tools;

import java.time.OffsetDateTime;

/**
 * Where a tool result comes from and when it was read.
 *
 * @param name        name of the Deployment Log instance (its MCP server name)
 * @param retrievedAt when the data was read from the Deployment Log
 */
public record Source(String name, OffsetDateTime retrievedAt) {
}
