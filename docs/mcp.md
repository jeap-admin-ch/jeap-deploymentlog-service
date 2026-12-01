# MCP Server

The optional module `jeap-deploymentlog-mcp` lets AI agents read the current deployment state and search the
deployment history of a Deployment Log instance via the [Model Context Protocol](https://modelcontextprotocol.io) (MCP). It builds on the
[jEAP MCP starter](https://github.com/jeap-admin-ch/jeap-spring-boot-mcp-starter), which provides the MCP endpoint
(Spring AI, `SYNC`, `STATELESS`, Streamable HTTP), OAuth2 authentication, execution limits, a stable error contract
and metrics.

The MCP endpoint is an addition to the REST API: the REST API keeps its HTTP basic authentication and is not
changed by the module.

## Tools

| Tool                   | Purpose                                                                                       |
|------------------------|-----------------------------------------------------------------------------------------------|
| `get_deployed_version` | The version of one component currently deployed on one environment (stage)                    |
| `get_components`       | The components deployed on an environment and/or of a system, with their version, paginated  |
| `find_deployments`     | The recorded deployments by system, component, environment, version, Jira issue, time and state, paginated: the deployment history |

All tools are read-only and only report what the Deployment Log knows. For the current state
(`get_deployed_version`, `get_components`), a version is only "deployed" once a **code** deployment of it has been
reported as successful: running, failed or cancelled deployments and configuration-only deployments do not change the
deployed version. `find_deployments` lists all recorded deployments, whatever their state.

### `get_deployed_version`

| Parameter       | Required | Description                                                                                         |
|-----------------|----------|-----------------------------------------------------------------------------------------------------|
| `componentName` | yes      | Name of the component, matched exactly (case-sensitive)                                             |
| `environment`   | yes      | Name of the environment, e.g. `DEV`, `REF`, `ABN`, `PROD`, matched case-insensitively               |
| `systemName`    | no       | Name (case-insensitive) or alias (exact) of the system; only needed if the component name exists in several systems |

```json
{
  "systemName": "jme",
  "componentName": "jme-order-service",
  "environment": "REF",
  "status": "DEPLOYED",
  "version": "1.42.0",
  "deployedAt": "2026-11-30T09:12:44.512+01:00",
  "undeployedAt": null,
  "deploymentId": "jme-order-service-ref-20261130-0912",
  "source": {"name": "deploymentlog", "retrievedAt": "2026-11-30T10:15:30.001+01:00"}
}
```

| `status`       | Meaning                                                                                                  |
|----------------|----------------------------------------------------------------------------------------------------------|
| `DEPLOYED`     | `version` is deployed; `deployedAt` is when its deployment completed                                     |
| `UNDEPLOYED`   | The component was undeployed from the environment at `undeployedAt`; no version is deployed there        |
| `NOT_DEPLOYED` | No deployment of the component on the environment is recorded (also once the housekeeping has removed an old undeployment) |

`deploymentId` is the id under which the deployment (or undeployment) was recorded, i.e. the `{id}` of
`PUT /api/deployment/{id}`. `source` names the instance (its MCP server name) and when the data was read.

### `get_components`

| Parameter           | Required | Description                                                           |
|---------------------|----------|-----------------------------------------------------------------------|
| `environment`       | *        | Only list this environment (case-insensitive)                         |
| `systemName`        | *        | Only list the components of this system (name or alias)               |
| `includeUndeployed` | no       | Also list components undeployed from an environment, default `false`  |
| `offset`            | no       | Number of entries to skip, default `0`                                |
| `limit`             | no       | Maximum number of entries, `1`–`500`, default `100`                   |

\* At least one of `environment` and `systemName` is required.

The result is a page `{items, total, offset, limit, nextOffset, source}`. Each item has the fields of
`get_deployed_version` without `source`. Items are ordered by system name, component name and environment staging
order; while `nextOffset` is set, calling again with `offset = nextOffset` returns the next page.

### `find_deployments`

| Parameter       | Description                                                                                          |
|-----------------|------------------------------------------------------------------------------------------------------|
| `systemName`    | Only deployments of this system (name case-insensitive, or alias)                                    |
| `componentName` | Only deployments of components with this name (exact); in all systems unless `systemName` is given  |
| `environment`   | Only deployments on this environment (case-insensitive)                                               |
| `version`       | Only deployments of this version (exact)                                                              |
| `jiraIssue`     | Only deployments whose changelog contains this Jira issue, e.g. `JEAP-1234` (case-insensitive)        |
| `from`          | Only deployments started at or after this time, ISO-8601 with offset, e.g. `2026-09-01T00:00:00+02:00` |
| `to`            | Only deployments started before this time (exclusive), ISO-8601 with offset                            |
| `state`         | Only deployments in this state: `STARTED` (still running), `SUCCESS`, `FAILURE`, `CANCELLED`           |
| `offset`        | Number of entries to skip, `0`–`10000`, default `0`                                                   |
| `limit`         | Maximum number of entries, `1`–`100`, default `20`                                                    |

All parameters are optional, but at least one filter is required; the given filters are combined with AND. The
filters are the ones of `GET /api/deployment-records`, with the name handling of the other tools (system aliases,
case-insensitive environments) plus the `state`. An unknown system, component or environment is an error rather than
an empty result.

The result is a page `{items, total, offset, limit, nextOffset, source}` ordered newest first by start time, then by
`deploymentId`. Each item:

```json
{
  "deploymentId": "jme-order-service-ref-20261130-0912",
  "systemName": "jme",
  "componentName": "jme-order-service",
  "environment": "REF",
  "version": "1.42.0",
  "state": "SUCCESS",
  "undeployment": false,
  "deploymentTypes": ["CODE"],
  "startedAt": "2026-11-30T09:10:02.100+01:00",
  "endedAt": "2026-11-30T09:12:44.512+01:00",
  "startedBy": "jenkins-jme",
  "jiraIssueKeys": ["JME-812", "JME-815"],
  "comparedToVersion": "1.41.0"
}
```

`startedBy` is who (usually which technical user) started the deployment, as reported by the pipeline; the tool
offers no filter on it. Deployments recorded between two calls shift the following pages; to page through a stable
result, pass `source.retrievedAt` of the first page as `to` in the following calls. Offsets are capped at 10000;
narrow the filters, e.g. with `from` and `to`, to look further back.

### Errors

A failed call is an MCP tool result with `isError: true` and a structured `{code, message}`. The message is meant
for the agent to correct its call, e.g. it lists the known environments or the components of the system.

| Code                    | Meaning                                                                      |
|-------------------------|------------------------------------------------------------------------------|
| `INVALID_PARAMETER`     | A parameter is missing, blank, longer than 255 characters, out of range, not a timestamp or not a Jira issue key, or a required filter is missing |
| `SYSTEM_NOT_FOUND`      | No system with this name or alias                                            |
| `COMPONENT_NOT_FOUND`   | No component with this name (in this system)                                 |
| `AMBIGUOUS_COMPONENT`   | The component name exists in several systems; pass `systemName`              |
| `ENVIRONMENT_NOT_FOUND` | No environment with this name                                                |
| `SOURCE_UNAVAILABLE`    | The Deployment Log database could not be read; the call can be retried later |

Missing deployments are therefore never errors (they are a `status`), and unknown names are never reported as
`NOT_DEPLOYED`. In addition, the codes of the jEAP MCP starter can occur: `FORBIDDEN`, `TIMEOUT`,
`CAPACITY_EXCEEDED`, `RESULT_TOO_LARGE` and `INTERNAL_ERROR` (with a correlation id for the log).

## Security

- **Authentication**: the MCP endpoint is an OAuth2 resource server (jEAP security starter). Requests without a
  valid bearer token are answered with `401` and a `WWW-Authenticate` header pointing to the protected resource
  metadata at `/.well-known/oauth-protected-resource`, from which an MCP client learns where to obtain a token.
  Issuer, signature, expiry and audience of the token are checked.
- **Function authorization**: all tools require the semantic role `<system-name>_@deployment_#read`, where
  `<system-name>` is `jeap.security.oauth2.resourceserver.system-name` of the instance. The module fails the
  startup if no system name is configured.
- **Data authorization**: deliberately none per system. Like the REST read API, every caller with the role may
  read the deployment state and history of all systems of the instance; they are not considered confidential
  between the teams using an instance. `find_deployments` returns `startedBy`, which the REST read API exposes as
  well; it is usually a technical user, but can name a person. The starter does not log tool parameters or results,
  and there is no filter by `startedBy`.
- The REST API (`/api/**`) keeps its HTTP basic authentication; a bearer token is not accepted there.

## Setting up an instance

1. Add the module next to `jeap-deploymentlog-web`. With `jeap-deploymentlog-service-instance` as Maven parent the
   version is managed; in a multi-module project, use the same version as for `jeap-deploymentlog-web`:

   ```xml
   <dependency>
       <groupId>ch.admin.bit.jeap</groupId>
       <artifactId>jeap-deploymentlog-mcp</artifactId>
   </dependency>
   ```

2. Configure the instance as a jEAP OAuth2 resource server and set the external URL of the MCP endpoint:

   ```yaml
   jeap:
     security:
       oauth2:
         resourceserver:
           system-name: jme                     # system part of the role jme_@deployment_#read
           authorization-server:
             issuer: https://keycloak.example.ch/realms/jme
     mcp:
       security:
         resource-uri: https://deploymentlog.example.ch/mcp
   ```

   Tokens must carry the instance's resource id in their audience (default: `spring.application.name`, see the
   jEAP security starter for `resource-id` and audience validation).

3. In the authorization server, give the users or clients of the agents the role `<system-name>_@deployment_#read`,
   and provide a client the MCP clients can use to obtain user tokens.

4. Route `/mcp` and `/.well-known/oauth-protected-resource` to the instance. Per-client rate limits belong to the
   ingress or API gateway (see the jEAP MCP starter).

### Defaults

The module contributes the following defaults with the lowest precedence; an instance can override each of them.

| Property                                            | Default         |
|-----------------------------------------------------|-----------------|
| `spring.ai.mcp.server.name`                         | `deploymentlog` |
| `spring.ai.mcp.server.type`                         | `SYNC`          |
| `spring.ai.mcp.server.protocol`                     | `STATELESS`     |
| `spring.ai.mcp.server.stateless.mcp-endpoint`       | `/mcp`          |
| `spring.ai.mcp.server.capabilities.resource/prompt/completion` | `false` (only tools) |
| `jeap.mcp.tools.get_deployed_version.timeout`       | `5s`            |
| `jeap.mcp.tools.get_components.timeout`             | `10s`           |
| `jeap.mcp.tools.find_deployments.timeout`           | `10s`           |
| `jeap.mcp.limits.max-concurrent-calls`              | `4`             |
| `jeap.mcp.tools.get_components.max-concurrent-calls` | `2`            |
| `jeap.mcp.tools.find_deployments.max-concurrent-calls` | `2`          |
| `jeap.deploymentlog.mcp.query-timeout-seconds`      | `4`             |

`spring.ai.mcp.server.name` is also returned as `source.name`, so an organisation running several instances can
tell them apart. The execution limits (`jeap.mcp.limits.*`, `jeap.mcp.tools.<name>.*`) are described in the jEAP MCP
starter.

### Protecting the database

Every tool call holds a database connection while it runs, from the same pool
(`spring.datasource.hikari.maximum-pool-size`, 10 by default) the REST API uses to record deployments. The defaults
above therefore keep agents from taking up that pool:

- At most 4 tool calls run at the same time per instance (2 each of `get_components` and `find_deployments`);
  further calls are rejected immediately with `CAPACITY_EXCEEDED` and can be retried. Raise the limits only together
  with the pool size.
- The queries of a tool call run with a transaction timeout of `jeap.deploymentlog.mcp.query-timeout-seconds`, which
  becomes the statement timeout: the database cancels a slow query itself, instead of letting it run on, holding
  its connection, after the starter has given up on the call at the tool timeout. Keep it below the tool timeouts.
  A cancelled query is reported as `TIMEOUT`.
- If the instance has a read replica, enable it (`jeap.datasource.replica.enabled`, see `jeap-spring-boot-tx`): the
  tool queries are read-replica transactions and then run on the replica instead of the primary database.

## Connecting a client

The endpoint is a Streamable HTTP MCP server at `https://<instance>/mcp`; the client signs in through the OAuth
flow it discovers from the `401` response. For example:

```bash
# GitHub Copilot CLI
copilot mcp add --transport http deploymentlog https://deploymentlog.example.ch/mcp

# Claude Code
claude mcp add --transport http deploymentlog https://deploymentlog.example.ch/mcp
```

For the GitHub Copilot plugin of the JetBrains IDEs and VS Code, add the server to `mcp.json`:

```json
{
  "servers": {
    "deploymentlog": {
      "type": "http",
      "url": "https://deploymentlog.example.ch/mcp"
    }
  }
}
```

The client versions tested end to end against a deployed instance are listed here once the instance has been
rolled out.

## Testing

`DeploymentLogMcpToolsIT` tests the module the way an AI client uses it: over HTTP with the MCP client and the
signed tokens of `jeap-spring-boot-mcp-starter-test`. It covers what only the assembled application shows (tool
schemas, token validation, OAuth metadata, the role, the error contract, the REST API next to the MCP endpoint);
the tool logic itself is covered by unit tests.

## Related

- [Getting Started](getting-started.md)
- [Configuration](configuration.md)
- [REST API](rest-api.md)
- [Architecture](architecture.md)
