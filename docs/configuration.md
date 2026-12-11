# Configuration

All properties of the Deployment Log Service are namespaced under `jeap.deploymentlog.*`. Baseline defaults
are defined in `deploymentlogDefaultProperties.properties` of the service library. See
[Getting Started](getting-started.md#5-configure-the-application) for a minimal configuration of an
instance.

Two of the property groups are bound with `ignoreUnknownFields = false`
(`…documentation-generator.confluence` and `…jira`), so a typo in one of their keys fails the startup
instead of being silently ignored.

## Documentation root URL

| Property                                  | Default | Description                                                                                                                              |
|-------------------------------------------|---------|--------------------------------------------------------------------------------------------------------------------------------------------|
| `jeap.deploymentlog.documentation.root-url` | —     | Prefix a generated Confluence page id is appended to. Used for the `GET /api/deployment-doc/…` redirect and for the remote links written into Jira issues. Required — the application does not start without it. |

Since the page id is appended verbatim, the value has to end where the id belongs, for example
`https://confluence.example.com/pages/viewpage.action?pageId=`. While the links target is `doc-service` (see
below), the property is still required but not used for new links.

## Documentation targets (Confluence and the Doc Service)

The deployment documentation moves from Confluence to the [jEAP Doc Service](https://github.com/jeap-admin-ch/jeap-doc-service).
Three switches control the move. They are independent, so an instance can feed both targets at the same time:

| Property                                             | Default      | Kind         | Description |
|------------------------------------------------------|--------------|--------------|-------------|
| `jeap.deploymentlog.documentation.confluence.enabled` | `true`       | transitional | Generates and publishes the Confluence pages and runs their repair, housekeeping and lag metrics. When off, no Confluence request is sent and no page tracking is written. Data retention still deletes the expired deployments. |
| `jeap.deploymentlog.doc-service.webhook.enabled`     | `false`      | lasting      | Calls the Doc Service's webhook after a deployment, an undeployment or a final state is recorded, see [Docs API](docs-api.md#webhook). |
| `jeap.deploymentlog.documentation.links-target`      | `confluence` | transitional | Where the deployment link (`GET /api/deployment-doc/{id}`) and the Jira issue links written from now on point: `confluence` or `doc-service`. |

The transitional switches go away together with the Confluence integration. The webhook switch stays: an instance
without a Doc Service keeps it off.

The usual sequence is:

| Phase | `confluence.enabled` | `webhook.enabled` | `links-target` | Effect |
|-------|----------------------|-------------------|----------------|--------|
| 0 - before the move | `true`  | `false` | `confluence`  | As before. |
| 1 - feed both       | `true`  | `true`  | `confluence`  | The Doc Service builds its site; users still land on Confluence. |
| 2 - switch links    | `true`  | `true`  | `doc-service` | New links point to the Doc Service; Confluence is still kept up to date. |
| 3 - Confluence off  | `false` | `true`  | `doc-service` | Only the Doc Service is fed. |

Prefix `jeap.deploymentlog.doc-service`:

| Property                     | Default | Description |
|------------------------------|---------|-------------|
| `webhook.enabled`            | `false` | See above. |
| `webhook.url`                | —       | URL of the Doc Service's webhook, e.g. `https://doc.example.com/doc-service/api/deployment-log/webhook`. Required while the webhook is on. |
| `webhook.client-registration`| —       | Id of the Spring Security OAuth2 client registration (client credentials) the webhook is called with. Its token must carry the Doc Service's role `deployment-log-notifications` / `write`. Required while the webhook is on. |
| `webhook.timeout`            | `10s`   | Connect and read timeout of the call. |
| `details-url-prefix`         | —       | URL of the deployment site's details page up to its query value. It must end in `?id=`, e.g. `https://doc.example.com/site/deployments/deployment/?id=`. The deployment link appends the percent-encoded external ID. Required while the links target is `doc-service`. |
| `site-url`                   | —       | Root URL of the deployment site, e.g. `https://doc.example.com/site/deployments/`. The Jira issue links point to `<site-url>changes/<project>/<issue>/`. A missing trailing slash is added. Required while the links target is `doc-service`. |

The application does not start with a combination that cannot work, and the error names the setting to change:

- Confluence off while the links target is still `confluence`: every new deployment link and Jira link would
  point to a Confluence page that is no longer generated. Move the links first (phase 2);
- the webhook on without its URL or client registration;
- `links-target: doc-service` with the webhook off;
- `links-target: doc-service` without `details-url-prefix` or `site-url`;
- a `details-url-prefix` that does not end in `?id=`.

An example of phase 2 (the client registration is that of Spring Security; keep the secret in the platform's secret
store):

```yaml
jeap:
  deploymentlog:
    documentation:
      links-target: doc-service
    doc-service:
      webhook:
        enabled: true
        url: https://doc.example.com/doc-service/api/deployment-log/webhook
        client-registration: doc-service
      details-url-prefix: https://doc.example.com/site/deployments/deployment/?id=
      site-url: https://doc.example.com/site/deployments/
spring:
  security:
    oauth2:
      client:
        registration:
          doc-service:
            provider: example-auth
            client-id: deploymentlog
            client-secret: ${DOC_SERVICE_CLIENT_SECRET}
            authorization-grant-type: client_credentials
        provider:
          example-auth:
            token-uri: https://auth.example.com/realms/example/protocol/openid-connect/token
```

## API users

The `/api/**` endpoints are secured with HTTP basic authentication against two in-memory users:

| Property                                   | Default          | Description                                              |
|--------------------------------------------|------------------|----------------------------------------------------------|
| `jeap.deploymentlog.read-user.username`    | `read`           | Username of the user with the role `deploymentlog-read`.  |
| `jeap.deploymentlog.read-user.password`    | `{noop}secret`   | Password of the read user, in Spring Security password-encoder format. |
| `jeap.deploymentlog.write-user.username`   | `write`          | Username of the user with the role `deploymentlog-write`. |
| `jeap.deploymentlog.write-user.password`   | `{noop}secret`   | Password of the write user, in Spring Security password-encoder format. |
| `jeap.deploymentlog.read-api.security-enabled` | `true`       | Require authentication with `deploymentlog-read` or `deploymentlog-write` for the `/api/deployment-records` collection and detail endpoints. Set to `false` only when an upstream access-control layer protects them. Existing `/api/deployment` endpoints remain protected. |

The defaults exist so that the library's own tests run out of the box and **must** be overridden in every
real deployment. Use an encoder prefix such as `{bcrypt}` for the passwords; `{noop}` stores them in clear
text and is only acceptable locally. See [REST API](rest-api.md#security) for which endpoint requires which
role.

## Docs API (OAuth2 resource server)

The [docs API](docs-api.md) (`/docs-api/**`) is served by the OAuth2 resource server of the jEAP security starter.
Every instance must configure it; **the application does not start without both properties**:

| Property                                                         | Description                                                                                          |
|------------------------------------------------------------------|------------------------------------------------------------------------------------------------------|
| `jeap.security.oauth2.resourceserver.system-name`                | System name of the semantic role `<system-name>_@deployment-documentation_#read` the docs API requires. |
| `jeap.security.oauth2.resourceserver.authorization-server.issuer` | Issuer of the tokens the Doc Service presents.                                                       |

Further `jeap.security.oauth2.resourceserver.*` properties (e.g. the audience via `spring.application.name`) are
those of the jEAP security starter. The `/api/**` endpoints keep their basic authentication (see above).

Prefix `jeap.deploymentlog.docs-api`, all optional:

| Property                        | Default | Description                                                                                          |
|---------------------------------|---------|------------------------------------------------------------------------------------------------------|
| `recompute-digests-on-startup`  | `true`  | After the start, queue the deployments without a current stored day tag (see [Stored day tags](docs-api.md#stored-day-tags)). A change of the payload version or link configuration queues all of them even with `false`. |
| `digest-retry-backoff`          | `PT15S` | Delay before the retry of a queue entry whose digest failed, doubling with each failure; set aside after 5 failures. |
| `digest-set-aside-retry-interval` | `PT1H` | Delay between two retries of the queue entries set aside after 5 failures, so that they get another chance without a start. |
| `digest-processing-interval`    | `PT15S` | Delay between the scheduled runs processing the queue of the stored day tags, a safety net next to the run after every write. |
| `read-timeout-seconds`          | `120`   | Timeout of a docs API read; the indexes compute every resource they list.                            |
| `index-refresh-enabled`         | `true`  | Computes the systems and Jira projects indexes in the background and serves them as stored (see [Stored indexes](docs-api.md#stored-indexes)). |
| `index-refresh-interval`        | `PT5M`  | Delay between two background computations of the indexes. Each one reads every system's current state and version flows and every deployment naming a Jira issue, changed or not: a shorter interval lets the indexes follow a write sooner, at that cost to the read replica. |
| `index-refresh-initial-delay`   | `PT10S` | Delay of the first background computation after the start. |
| `index-refresh-timeout-seconds` | `600`   | Timeout of a background computation of an index. The refresh holds its lock for at most four times this timeout plus 5 minutes (at least 30 minutes): two indexes, each attempted twice after a database failover. |
| `index-max-age`                 | `PT20M` | Age above which a stored index is no longer served; requests then compute it. Keep it a few intervals above `index-refresh-interval`, so that a single failed refresh does not make requests compute the indexes. |
| `index-cache-ttl`               | `PT1M`  | How long each instance keeps an index a request computed (no stored one to serve); `PT0S` disables the cache. |

## Persistence

| Property                                                    | Default | Description |
|-------------------------------------------------------------|---------|-------------|
| `spring.jpa.properties.hibernate.default_batch_fetch_size`  | `100`   | Loads the lazy collections and associations of up to this many entities in one query, e.g. for a docs API day, a batch of digests or a generated Confluence page. Set by the service for every module; override it in the instance's configuration. |

## Confluence

Prefix `jeap.deploymentlog.documentation-generator.confluence`. Unknown keys under this prefix fail the
startup.

| Property                              | Default | Description                                                                                                    |
|---------------------------------------|---------|------------------------------------------------------------------------------------------------------------------|
| `url`                                 | —       | Base URL of the Confluence instance.                                                                            |
| `space-key`                           | —       | Key of the Confluence space the documentation is generated into.                                                |
| `root-page-id`                        | —       | Id of the existing `Deployments` page used as the generated tree's root. No additional `Deployments` child is created. |
| `username`                            | —       | Technical user with write permission on the page tree.                                                          |
| `password`                            | —       | Password of the technical user. Excluded from the configuration log output.                                     |
| `deployment-history-max-show`         | `50`    | Number of deployments listed on a deployment history page and on a deployment history overview page.            |
| `component-flow-max-show`              | `50`    | Maximum number of latest version histories rendered on each component page. Must be greater than zero; no deployment data is deleted. |
| `change-view-activity-period`           | `P30D`  | Activity period for Jira project pages below `Changes`. An issue is active when a deployment was started in this period. Accepts Spring Boot duration values and must be greater than zero. |
| `deployment-history-overview-max-time`| `P7D`   | Only deployments started within this duration appear on the deployment history overview pages.                  |
| `structure-cache-max-age` | `PT5M` | Maximum reuse time per instance for a successfully synchronized documentation structure. Metadata changes or generation failures invalidate it earlier; `PT0S` disables reuse. The next ordinary request after expiry performs a full reconciliation. |
| `retry-on-conflict-wait-duration`     | `PT10S` | How long to wait before re-reading the page and retrying an update that Confluence rejected as a conflict (HTTP 409). |
| `mock-confluence-client`              | `false` | Replaces the Confluence client with a mock that generates no pages. For local development and tests only.       |

## Jira

Prefix `jeap.deploymentlog.jira`. Unknown keys under this prefix fail the startup.

| Property          | Default | Description                                                                                                                |
|-------------------|---------|--------------------------------------------------------------------------------------------------------------------------------|
| `url`             | —       | Base URL of the Jira instance. The client calls its `rest/api/2` endpoints.                                                    |
| `app-id`          | —       | Application id of the linked Confluence instance in Jira. Together with the normalized Issue Key it forms the stable `globalId` of the DeploymentLog issue-page remote link. |
| `username`        | —       | Technical user. Needs browse permission on the referenced projects and permission to add remote links.                        |
| `password`        | —       | Password of the technical user. Excluded from the configuration log output.                                                   |
| `mock-jira-client`| `false` | Replaces the Jira client with a mock. For local development and tests only.                                                   |
| `retry-delay-ms`  | `2000`  | Delay in milliseconds before the first retry of a failed Jira request; doubled for every further retry.                        |
| `label-check-exempt-issue-types` | `Epic` | Issue type names exempt from the `R4DEPLOY` label check of the ready-for-deploy check (they only need to exist). Matched case-insensitively against the issue type name Jira returns for the technical user; renaming or translating an issue type can silently remove the exemption. |

## Documentation generator

Prefix `jeap.deploymentlog.documentation-generator.config`.

| Property                       | Default | Description                                                                                                          |
|--------------------------------|---------|--------------------------------------------------------------------------------------------------------------------------|
| `remedy-change-link-root-url`  | —       | Prefix the `remedyChangeId` of a deployment is appended to, turning it into a link on the generated page. A missing trailing slash is added. If unset, the id is rendered without a link. |

## Deployment version history

The configuration prefix remains `jeap.deploymentlog.flow` for compatibility.

| Property | Default | Description |
| --- | --- | --- |
| `enabled` | `true` | Enables classification and metrics for CODE deployments. |
| `start-environment` | — | Start stage; defaults to the unique environment with `development=true`. |
| `default-final-deployment-environment` | — | End stage; defaults to the unique environment with `productive=true`. |

Relevant stages are all environments between start and end inclusive, sorted by `stagingOrder`. Their orders must
be distinct, and the start must not follow the end. Blank, unknown or ambiguous configuration fails startup.
Deployments outside this range remain recorded without a staging type. Missing or empty request
`finalDeploymentEnvironments` means no AutoStaging; it never defaults to the configured end stage.

## Deployment and version metrics

| Property | Default | Description |
| --- | --- | --- |
| `jeap.deploymentlog.metrics.deployment-refresh-interval` | `PT30S` | Refreshes persistent deployment and version metric totals on every replica. Spring Boot duration syntax is supported. |

The former `flow-open-refresh-interval` setting is obsolete. Version history has no open or terminal lifecycle.
See [Operations](operations.md#metrics) for the replacement metrics and ratio formulas.

## Docgen execution and scheduled jobs

The scheduled-job properties use the prefix `jeap.deploymentlog.documentation-generator.scheduled`. Execution limits
and the legacy housekeeping cron use the same `documentation-generator` namespace. See
[Operations](operations.md#scheduled-jobs) for what the jobs do.

| Property                                                                | Default          | Description                                                                                                     |
|-------------------------------------------------------------------------|------------------|-------------------------------------------------------------------------------------------------------------------|
| `jeap.deploymentlog.documentation-generator.scheduled.cron`             | `0 0/10 * * * *` | Cron expression of the repair job generating missing and outdated pages. Set to `-` to disable the job.           |
| `jeap.deploymentlog.documentation-generator.scheduled.retried-pages-limit` | `50`          | Maximum number of deployment pages that one repair run picks up.                                                |
| `jeap.deploymentlog.documentation-generator.scheduled.min-age-minutes`  | `5`              | Minimum age of a deployment before the repair job regenerates its page — younger ones are assumed to be still in progress. |
| `jeap.deploymentlog.documentation-generator.scheduled.max-age-minutes`  | `10080`          | Maximum deployment age for repair discovery (7 days, based on `startedAt`). Persisted pending generation requests remain eligible beyond this limit. Must exceed `min-age-minutes`. |
| `jeap.deploymentlog.documentation-generator.scheduled.keep-deployment-page-per-env-count` | `200` | Legacy fallback for the number of deployment pages kept when the new `housekeeping.confluence-pages.keep-per-environment` property is not set. |
| `jeap.deploymentlog.documentation-generator.housekeeping.cron`          | `0 30 3 * * *`   | Cron expression of the housekeeping job deleting outdated pages. Set to `-` to disable the job.                   |
| `jeap.deploymentlog.documentation-generator.async.queue-capacity`       | `512`            | Maximum number of queued, deduplicated Docgen tasks. A live task may displace a queued deployment-repair task, which remains discoverable by the repair job. |
| `jeap.deploymentlog.documentation-generator.async.live-task-burst`      | `10`             | Number of live deployment tasks that may run consecutively before one queued background task is selected.        |
| `jeap.deploymentlog.documentation-generator.lock-acquire-timeout`       | `PT30S`         | Maximum time a Docgen task waits for a per-system or documentation-structure lock. History refreshes retry lock timeouts up to three times. |
| `jeap.deploymentlog.documentation-generator.history-lock-retry-delay` | `PT30S` | Delay before each of up to three history-refresh retries after a lock timeout. Must not be negative; retries share the bounded background queue and do not block its worker during the delay. |

The repair job processes never-attempted missing or outdated pages oldest-first, then rotates by the persistent last
attempt time. Discovery is limited to the last seven days by default (previously one day); persisted pending generation
requests remain eligible regardless of maximum age. A permanently failing page cannot prevent the remaining eligible
backlog from being processed. Explicit instance settings for `max-age-minutes` override the new default.

The common housekeeping run supports the following properties. The legacy
`jeap.deploymentlog.documentation-generator.housekeeping.cron` remains the fallback when the new cron property is
not set.

| Property | Default | Description |
| --- | --- | --- |
| `jeap.deploymentlog.housekeeping.cron` | legacy cron property | Cron expression for the common page cleanup, data retention, component-page reconciliation and undeployed-component cleanup run. The new property takes precedence. |
| `jeap.deploymentlog.housekeeping.confluence-pages.enabled` | `true` | Enables only cleanup of old Confluence deployment pages. |
| `jeap.deploymentlog.housekeeping.confluence-pages.min-age` | `7d` | Minimum page age before it may be removed. Must be positive. |
| `jeap.deploymentlog.housekeeping.confluence-pages.keep-per-environment` | `200` | Number of deployment pages retained per system and non-productive environment regardless of age. |
| `jeap.deploymentlog.housekeeping.data-retention.enabled` | `false` | Enables permanent deletion of expired deployment data. |
| `jeap.deploymentlog.housekeeping.data-retention.duration` | none | Minimum retention duration. Required and positive when data retention is enabled. |
| `jeap.deploymentlog.housekeeping.data-retention.batch-size` | `500` | Maximum number of deployment candidates selected in one run. |
| `jeap.deploymentlog.housekeeping.component-pages.enabled` | `true` | Reconciles tracked component pages and removes pages whose component has no relevant CODE deployment. |
| `jeap.deploymentlog.housekeeping.component-pages.batch-size` | `100` | Maximum number of obsolete tracked component pages reconciled in one run. Must be positive. |
| `jeap.deploymentlog.housekeeping.undeployed-components.enabled` | `true` | Deletes the tombstones of components undeployed longer ago than the retention, so they are no longer reported as undeployed. |
| `jeap.deploymentlog.housekeeping.undeployed-components.retention-days` | `730` | How many days an undeployed component is still reported as undeployed on an environment. Must be positive. |

Data retention uses `Deployment.started_at`. It deletes `SUCCESS`, `FAILURE` and `CANCELLED` deployments, and protects
`STARTED` deployments and deployments referenced as the current component version
of a stage. Each deployment is evaluated independently. Data retention is deliberately disabled by default until an
operator configures the applicable retention duration.

## Database

The service requires PostgreSQL. Only the datasource has to be configured — the JPA, Hikari and Flyway
settings come with the library:

```yaml
spring:
  datasource:
    url: jdbc:postgresql://db-host:5432/deploymentlog
    username: ${DB_USERNAME}
    password: ${DB_PASSWORD}
```

Defaults set by `deploymentlogDefaultProperties.properties` that an instance should not override:
`spring.jpa.hibernate.ddl-auto=none`, `spring.jpa.generate-ddl=false`, `spring.jpa.open-in-view=false`,
the PostgreSQL dialect and driver, `spring.flyway.enabled=true`, and a Hikari pool of 10 connections named
after `spring.application.name`.

Flyway migrates the schema at startup from the migrations bundled in `jeap-deploymentlog-persistence`
(`db/migration`), picked up through the default `spring.flyway.locations`.

## MCP server

The optional module `jeap-deploymentlog-mcp` is configured with the jEAP MCP starter (`jeap.mcp.*`) and Spring AI
(`spring.ai.mcp.server.*`), both with defaults contributed by the module. The MCP endpoint is open
(`jeap.mcp.security.anonymous-access` defaults to `true`); since the instance is an OAuth2 resource server, it needs
`jeap.mcp.security.resource-uri`, the external URL of the MCP endpoint, see [Security](mcp.md#security). Its
own property `jeap.deploymentlog.mcp.query-timeout-seconds` (default 4) is the transaction timeout of the tool
queries. See [MCP Server](mcp.md#setting-up-an-instance) and [Protecting the database](mcp.md#protecting-the-database).

## Related

- [Getting Started](getting-started.md)
- [REST API](rest-api.md)
- [MCP Server](mcp.md)
- [Operations](operations.md)
