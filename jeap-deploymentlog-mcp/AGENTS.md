# AGENTS.md: jeap-deploymentlog-mcp

The opt-in MCP server with the read-only tools `get_systems`, `get_components`, `get_deployed_version` and
`find_deployments`. Tools, errors, security and defaults are in [MCP Server](../docs/mcp.md).

## Security

- The MCP endpoint is **open by design**: the module defaults `jeap.mcp.security.anonymous-access=true`, and the REST
  API stays on HTTP Basic auth. Every tool needs `@PreAuthorize("permitAll()")`; the starter fails the startup for a
  tool without `@PreAuthorize`.
- Every instance is an OAuth2 resource server (for the docs API), so the MCP starter runs in OAuth mode. It needs
  `jeap.mcp.security.resource-uri` and rejects an invalid token with 401.

## Writing a tool

- Put server defaults into `DeploymentLogMcpEnvironmentPostProcessor`, not into a `@PropertySource`: Spring AI picks
  its transport by a condition on `spring.ai.mcp.server.protocol`.
- Run queries in `@TransactionalReadReplica(timeoutString = QueryTimeouts.READ_TIMEOUT_SECONDS)` and map entities
  inside the transaction. Tools run on a separate thread.
- Reuse the building blocks: `NameResolver` (stage, system and component lookup with agent-friendly errors),
  `ToolParameters`, `ResultPage` (offset paging that echoes the resolved filters once; entries leave out the fields
  the filters fix, see `withoutFilteredFields`) and `SourceProvider`.
- Report business errors as `McpToolException` with a code of `ToolErrorCodes`. Database failures map to
  `SOURCE_UNAVAILABLE`, query timeouts to `TIMEOUT`. A missing required parameter is rejected by the MCP SDK's schema
  validation before the tool runs.
- Keep result sizes small: `get_components` requires `systemName` for that reason.
- Keep the default concurrency limits below the Hikari pool size (10).

## Result serialization

Spring AI serializes tool results with its JVM-wide default `JsonMapper`, not the application's, so `spring.jackson.*`
has no effect on them. Annotate the result records with `@JsonInclude(NON_NULL)` and return no `null`
(`ToolResultJsonTest`).
