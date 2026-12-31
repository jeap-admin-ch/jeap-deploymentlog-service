# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.0.0/), and this project adheres
to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [20.3.0] - 2026-12-31

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 44.6.1 → 44.7.0 (minor)

## [20.2.2] - 2026-12-31

### Changed
- Maven wrapper: use the script-only wrapper of maven-wrapper 3.4.0 without the `maven-wrapper.jar`

## [20.2.1] - 2026-12-30

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 44.6.0 → 44.6.1 (patch)

## [20.2.0] - 2026-12-30

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 44.5.0 → 44.6.0 (minor)
- **org.sahli.asciidoc.confluence.publisher:asciidoc-confluence-publisher-client**: 0.36.0 → 0.37.0 (minor)

## [20.1.0] - 2026-12-30

### Dependencies
- **net.javacrumbs.shedlock:shedlock-spring**: 7.12.0 → 7.13.0 (minor)
- **net.javacrumbs.shedlock:shedlock-provider-jdbc-template**: 7.12.0 → 7.13.0 (minor)
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 44.1.0 → 44.5.0 (minor)

## [20.0.0] - 2026-12-22

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 43.4.0 → 44.1.0 (major)

## [19.3.0] - 2026-12-18

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 43.3.0 → 43.4.0 (minor)

## [19.2.0] - 2026-12-18

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 43.1.0 → 43.3.0 (minor)

## [19.1.0] - 2026-12-16

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 43.0.0 → 43.1.0 (minor)

## [19.0.0] - 2026-12-16

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 42.7.0 → 43.0.0 (major)

## [18.4.3] - 2026-12-15

### Fixed
- The docs API's version flows of a system load each component's code deployments with their changelog, its Jira
  issue keys and their final deployment environments in one query. Before, these were loaded lazily, three queries per
  deployment, so the version flows of a system with tens of thousands of deployments took more than a hundred
  thousand queries: the request could outlast the Doc Service's read timeout, which left its full import partial, and
  every index refresh, which builds every system's version flows, paid the same. The answer is unchanged.

## [18.4.2] - 2026-12-15

### Fixed
- A docs API index refresh running when the instance shuts down stops before its next system or Jira project, and
  releases its lock while the data source is still open. Before, the shutdown waited 30 seconds for it and then closed
  the data source under it: the refresh logged several `ERROR`s, counted as failed, and its lock stayed held for up to
  `lockAtMostFor` (45 minutes by default), so that no instance refreshed the indexes until then.
- Creating an alias, or renaming a system, to a name that several systems have ignoring case is refused with `400`
  (name already taken) again. Since 18.4.1 it was answered `409 AMBIGUOUS_SYSTEM_NAME`, which asks for an exact name
  the caller cannot give.

## [18.4.1] - 2026-12-14

### Fixed
- The docs API's systems and Jira projects indexes no longer hold every deployment in memory while they are computed.
  The background refresh, and a request computing an index itself, now compute one system and one Jira project at a
  time and clear the JPA persistence context after each, in the same read transaction. Before, the whole deployment
  history stayed in memory until the end of each refresh, a memory and CPU peak every few minutes on a large
  instance. The indexes are byte-identical to before.
- Two systems whose names differ only in case are each found by their own name: a system is looked up by its exact
  name first, then by the only system with that name ignoring case, then by alias. Before, every lookup of either
  name failed with `IncorrectResultSizeDataAccessException` - in the docs API (`500`), when recording a deployment, in
  the documentation generation and when writing Jira links. A name that matches several systems ignoring case and
  none exactly is answered `409` as a problem document, by the docs API and by `/api/**` (`errorCode`
  `AMBIGUOUS_SYSTEM_NAME`), and by the MCP tools with the error code `AMBIGUOUS_SYSTEM_NAME` naming the candidates.

## [18.4.0] - 2026-12-13

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 42.6.0 → 42.7.0 (minor)

## [18.3.0] - 2026-12-11

### Added
- The jEAP Doc Service as a documentation target, in three independent switches, so that an instance can move from
  Confluence step by step (see `docs/configuration.md`, "Documentation targets"):
  - `jeap.deploymentlog.doc-service.webhook.enabled` (default `false`): calls the Doc Service's deployment-log
    webhook after a deployment start, an undeployment or a final state is recorded, after the commit and outside the
    request, with an OAuth2 client registration (`…webhook.url`, `…webhook.client-registration`, `…webhook.timeout`).
    A failing call is logged and never fails the recording. A repeated recording or final state calls it no more.
  - `jeap.deploymentlog.documentation.links-target` (`confluence` by default, or `doc-service`): with `doc-service`,
    `GET /api/deployment-doc/{id}` redirects to the deployment's details page on the Doc Service
    (`jeap.deploymentlog.doc-service.details-url-prefix`), and the Jira issue links point to the issue pages of the
    Doc Service (`jeap.deploymentlog.doc-service.site-url`), replacing the Confluence link under the same `globalId`.
    `repairJiraLinks` rewrites them for a date range.
  - `jeap.deploymentlog.documentation.confluence.enabled` (default `true`): when off, no Confluence page is generated,
    repaired or deleted and Confluence is not called; data retention still runs.
- The application refuses to start with a combination of these settings that cannot work, naming the setting to
  change.
- Flyway migration V41 (`jira_issue_remote_link`): the Doc Service link last written to each Jira issue.

## [18.2.1] - 2026-12-10

### Fixed
- An instance with the actuator on a port of its own (`management.server.port`) no longer fails to start with
  "DocsApiConfiguration: No default constructor found": springdoc fetches the docs API's OpenAPI group before
  constructor injection is available, so the group no longer needs an instance of `DocsApiConfiguration`.

## [18.2.0] - 2026-12-09

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 42.5.0 → 42.6.0 (minor)

## [18.1.0] - 2026-12-09

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 42.2.0 → 42.5.0 (minor)

## [18.0.1] - 2026-12-09

### Fixed
- An instance with the actuator on a port of its own (`management.server.port`) no longer fails to start with
  "DocsApiConfiguration: No default constructor found": springdoc fetches the docs API's OpenAPI group before
  constructor injection is available, so the group no longer needs an instance of `DocsApiConfiguration`.

## [18.0.0] - 2026-12-07

### Added
- Read-only docs API `/docs-api` for the jEAP Doc Service, see docs/docs-api.md.
- Stored ETags of the deployment days and background computation of the docs API indexes (migrations V39, V40).
- Job `POST /api/jobs/docs-api/digests` to recompute the stored ETags.

### Changed
- Hibernate loads lazy collections in batches (`default_batch_fetch_size=100`) in every module.
- **Breaking:** an instance must configure `jeap.security.oauth2.resourceserver.system-name` and
  `…authorization-server.issuer`, see docs/configuration.md#docs-api-oauth2-resource-server.
- **Breaking (MCP):** `jeap-deploymentlog-mcp` needs `jeap.mcp.security.resource-uri`, see docs/mcp.md#security.
- **Upgrade note:** V40 builds indexes that block writes on large databases, and a rolling upgrade needs one call of
  the digests job afterwards, see docs/docs-api.md#stored-day-tags.

## [17.1.0] - 2026-12-06

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 42.0.0 → 42.2.0 (minor)

## [17.0.0] - 2026-12-03

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.46.0 → 42.0.0 (major)

## [16.35.0] - 2026-12-03

### Added

- MCP tool `get_systems`: all systems with their aliases and the number of components currently deployed per
  environment, so an agent can find the system name for the other tools and get an overview of what is deployed
  where.

### Changed

- MCP tool `get_components` now requires `systemName`; `environment` remains an optional filter. Listing a whole
  environment returned hundreds of entries, too many for an agent; use `get_systems` for the overview instead.
- The MCP tool results leave out fields without a value instead of returning them as `null` (e.g. `undeployedAt` of
  a deployed component, `nextOffset` on the last page, `endedAt` of a running deployment).
- `get_components` returns at most 200 entries per page (was 500).
- The pages of `get_components` and `find_deployments` give the applied filters once, in `filters`, with the stored
  names (e.g. the system name for an alias); the fields these filters fix are left out of the entries.
- `get_components` and `get_deployed_version` no longer return `deploymentId`: no tool takes it, and
  `find_deployments` finds the deployment by component, environment and version (and still returns its
  `deploymentId`).

## [16.34.0] - 2026-12-02

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.45.1 → 41.46.0 (minor)

## [16.33.0] - 2026-12-02

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.44.0 → 41.45.1 (minor)

## [16.32.0] - 2026-11-30

### Added

- Optional module `jeap-deploymentlog-mcp`: an MCP server (jEAP MCP starter) with the read-only tools
  `get_deployed_version` and `get_components` for AI agents. The MCP endpoint is open: it requires no
  authentication, and the instance does not need to be a jEAP OAuth2 resource server; the REST API keeps HTTP basic
  auth. Default concurrency limits and a query timeout keep agent calls from taking up the database connection pool.
  See [docs/mcp.md](docs/mcp.md).
- MCP tool `find_deployments`: searches the deployment history by system, component, environment, version, Jira
  issue, time range and state, paginated newest first.

### Changed

- Searching deployments by Jira issue (`GET /api/deployment-records?jiraIssue=…`, `find_deployments`) uses an index
  instead of checking every deployment, and so do the queries behind the generated Jira project and issue pages;
  all of them compare the stored issue key directly. Migration V38 normalizes the Jira issue keys recorded before
  they were normalized on write (trimmed, upper case; equivalent duplicates within a changelog are removed) and adds
  the indexes on `changelog_jira_issue(issue_key)` and `deployment(changelog_id)`.
- The deployment search accepts an optional state filter (`DeploymentSearchCriteria.state`).

## [16.31.0] - 2026-11-29

### Dependencies
- **net.javacrumbs.shedlock:shedlock-spring**: 7.11.0 → 7.12.0 (minor)
- **net.javacrumbs.shedlock:shedlock-provider-jdbc-template**: 7.11.0 → 7.12.0 (minor)

## [16.30.0] - 2026-11-26

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.42.0 → 41.44.0 (minor)

## [16.29.0] - 2026-11-25

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.41.0 → 41.42.0 (minor)

## [16.28.0] - 2026-11-22

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.39.0 → 41.41.0 (minor)

## [16.27.0] - 2026-11-18

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.37.0 → 41.39.0 (minor)

## [16.26.0] - 2026-11-15

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.36.0 → 41.37.0 (minor)

## [16.25.0] - 2026-11-11

### Dependencies
- **net.javacrumbs.shedlock:shedlock-spring**: 7.10.1 → 7.11.0 (minor)
- **net.javacrumbs.shedlock:shedlock-provider-jdbc-template**: 7.10.1 → 7.11.0 (minor)
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.34.0 → 41.36.0 (minor)

## [16.24.0] - 2026-11-09

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.29.1 → 41.34.0 (minor)

## [16.23.2] - 2026-11-01

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.29.0 → 41.29.1 (patch)

## [16.23.1] - 2026-10-30

### Fixed

- Link components on system pages, deployment pages and undeployment pages to their DeploymentLog component pages
  instead of the Archrepo pages, which are no longer published to Confluence. A component without a component page
  is shown as plain text. When a deployment creates the component page, the system page and the deployment page are
  written once more, so that they link to it from the component's first deployment on. Existing pages keep the old
  link until they are regenerated, e.g. with `POST /api/jobs/docgen/system/{systemName}`.

## [16.23.0] - 2026-10-28

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.27.0 → 41.29.0 (minor)

## [16.22.0] - 2026-10-27

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.25.0 → 41.27.0 (minor)

## [16.21.0] - 2026-10-27

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.23.0 → 41.25.0 (minor)

## [16.20.0] - 2026-10-21

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.21.0 → 41.23.0 (minor)

## [16.19.0] - 2026-10-20

### Changed

- The Jira change view (Jira project and issue pages below `Changes`, and the Jira remote links) is no longer
  regenerated within every deployment run. A deployment run records a pending request per referenced Jira issue in
  the new table `jira_change_view_request`; one background task per Jira project processes all pending requests of
  that project. A burst of deployments referencing the same Jira issues therefore regenerates the change view a few
  times instead of once per deployment, and a failing change view no longer keeps the deployment page pending.
  The missing page generation job resubmits refreshes pending for longer than `min-age-minutes`.
- The stable Jira remote link of an issue page is only written when the issue page is new or was recreated. The page
  ID it was written for is stored in the new column `jira_issue_page.remote_link_page_id`; the first generation after
  upgrading writes each link once more. `repairJiraLinks` still writes the links unconditionally.
- A Jira project page is written a second time in the same run only when new or recreated issue pages change its
  links; otherwise it is written once.
- Refreshing the Jira change view of one project only reads the deployments referencing that project's issues,
  instead of building the pages of all active Jira projects and discarding the others.
- The global ShedLock `docgen:jira-changes` is replaced by one lock per Jira project,
  `docgen:jira-project:<PROJECTKEY>`, so the change views of different projects are generated concurrently across
  instances. During a rolling upgrade, an old and a new instance do not exclude each other on the Jira change view;
  a concurrent update of the same page is handled by the Confluence conflict retry.

### Added

- Gauge `deploymentlog.docgen.jirachangeview.lag`: the number of Jira issues with a change view refresh pending for
  longer than `min-age-minutes`.

## [16.18.0] - 2026-10-18

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.20.0 → 41.21.0 (minor)
- **org.sahli.asciidoc.confluence.publisher:asciidoc-confluence-publisher-client**: 0.35.0 → 0.36.0 (minor)

## [16.17.0] - 2026-10-15

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.19.0 → 41.20.0 (minor)

### Changed

- An undeployment no longer deletes the component's `EnvironmentComponentVersionState` row; it keeps it as a
  tombstone pointing at the `UNDEPLOYED` deployment instead, recording when the component was undeployed.
- `GET /api/environment/{environmentName}/components` now also returns `undeployed` and `undeployedAt` for
  each component, and accepts an `includeUndeployed` query parameter (default `false`) to opt in to seeing
  undeployed components. Existing callers that do not pass the parameter see no change in behaviour.
- `GET /api/system/{systemName}` still lists a component undeployed from an environment, now with `undeployed`
  and `undeployedAt` set for that environment; `version` and `deployedAt` are `null` for such an entry.
- The system page in Confluence no longer lists a component once it is undeployed from every environment.

### Added

- Housekeeping deletes the tombstones of components undeployed more than
  `jeap.deploymentlog.housekeeping.undeployed-components.retention-days` (default 730) ago, so they are no longer
  reported at all. It runs with the common housekeeping job and can be switched off with
  `jeap.deploymentlog.housekeeping.undeployed-components.enabled=false`.

### Downgrade note

- This only concerns downgrading the deployment log service itself to a version before this one. Deploying,
  undeploying and redeploying components is not affected. An earlier version does not know about tombstones and
  reports every component undeployed in the meantime as still deployed. Before downgrading, delete the
  tombstones:
  ```sql
  delete from environment_component_version_state
  where deployment_id in (select id from deployment where sequence = 'UNDEPLOYED');
  ```

## [16.16.1] - 2026-10-14

### Fixed

- Escape deployment data rendered into the Confluence storage XHTML of deployment letters, undeployment letters,
  system overview pages and deployment history pages. Deployment attributes containing XML markup characters
  (e.g. `startedBy` values such as `CI <user@example.com>`) previously produced invalid storage XHTML, making
  Confluence reject the affected page with `Error parsing xhtml`.

## [16.16.0] - 2026-10-12

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.18.1 → 41.19.0 (minor)

## [16.15.0] - 2026-10-11

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.17.1 → 41.18.1 (minor)

## [16.14.0] - 2026-10-07

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.14.0 → 41.17.1 (minor)

## [16.13.0] - 2026-10-07

### Changed

- Exclude configurable Jira issue types (`Epic` by default) from the `R4DEPLOY` label check of the
  ready-for-deploy check. Issues of an exempt type are no longer reported as missing the label or as not
  found; they are simply ignored by the check. The exempt issue type names are configurable via
  `jeap.deploymentlog.jira.label-check-exempt-issue-types` (defaults to `Epic`) and matched case-insensitively
  against the issue type name Jira returns for the technical user.

## [16.12.1] - 2026-10-06

### Fixed

- Preserve pending page-generation requests during full and per-system regeneration, including migration.
  Complete only the captured requests after all pages succeed, keeping partial failures repairable.
  Refresh system overviews after token capture and history links after component-page generation.

- Return HTTP 200 without enqueueing documentation when deployment creation reuses an existing deployment.
  Defer retention-refresh lock contention without warning logs or generation-error metrics.

- Cache merged environment history pages by UUID and defer shared-lock contention without invalidating
  the documentation structure or counting a generation error. Bound tracking reads to short transactions.

- Retry deployment creation after a recoverable AWS JDBC connection failover in a fresh transaction,
  preserving idempotency by external deployment ID.

- Release database transactions before Confluence and Jira calls during documentation generation.
  Materialize render data in short transactions and persist page tracking separately; use renewable
  distributed locks to serialize component and Jira page generation without holding database row locks.
  Keep derived history/list-page deletes during system merges in a short write transaction.
  Establish a pending request for tokenless repairs so partial generation failures remain retryable.
  Isolate shared Jira/component lock names from system lock names to avoid nested lock collisions.

## [16.12.0] - 2026-10-01

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.13.0 → 41.14.0 (minor)

## [16.11.0] - 2026-09-30

### Changed

- Expose cumulative retained-version staging latency buckets so dashboards can estimate the overall median across selected components.
- Reuse successfully synchronized documentation structures for up to five minutes per instance during deployment,
  history and retention page generation, avoiding a global structure lock and full Confluence traversal on every request.
  Check system/group metadata and tracked structure locations before reuse; explicit regeneration still forces reconciliation.
  Refresh the affected system overview on every deployment and invalidate cached structures after generation failures.
  Configure `confluence.structure-cache-max-age` to adjust the lifetime or use `PT0S` to disable reuse.

### Fixed

- Deduplicate version arrivals by stable component UUID and version name across system renames and merges;
  update metric labels to current names and remove obsolete series. Backfill identities only from retained deployments.
- Strip trailing slashes from Confluence URLs without regex backtracking when generating component page links.
- Link component names to tracked component pages in both deployment history views, using plain text when no page is tracked.
- Calculate time-window version throughput with durable `version_start_arrivals_total` and `version_end_arrivals_total`
  counters instead of retained-version gauges. V35 adds version identity to existing deployment metric events;
  reconciliation runs before retention and metric initialization. Historical Prometheus windows cannot be backfilled.

## [16.10.0] - 2026-10-01

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.10.0 → 41.13.0 (minor)

## [16.9.1] - 2026-09-30

### Fixed

- Show the highest reported staging target within the configured start/end range on component pages.
  Include the current stage when it is the highest reported relevant stage, label the column "Ziel-Stage",
  and retain the complete reported environment list.
- Link components in system deployment histories and stage history overviews to their DeploymentLog component pages
  instead of the Archrepo pages.

## [16.9.0] - 2026-09-30

### Fixed

- Retry history refreshes after system or structure
  lock timeouts up to three times with a configurable 30-second delay, coalescing queued requests without blocking the
  worker during retry delays. Log exhausted lock retries at INFO with affected environments, the cause and the next-generation recovery path;
  pending in-memory retries do not survive restart.

### Removed

- Remove the legacy `deployment.flow_id` column and `flow` table with V34 after the deployment-history rollout.
  Retained deployments, staging types, explicit targets, component versions and current-stage snapshots remain unchanged.
  V33 remains unchanged; no deployments are copied, deleted or reclassified.

- Remove the release-1 legacy-flow retention guard, obsolete test settings and unused target selection.
  Rename staging configuration classes, deployment metrics and page-cleanup methods to match deployment-history semantics.
  Existing configuration property names remain supported.

### Upgrade requirements

- Deploy this release only after every instance and writing job runs at least 16.8.0. Rolling updates from 16.8.0
  remain supported; rollback to versions before 16.8.0 is no longer supported after V34.
- Pause data retention for the migration window and restore its configured setting after successful migration.
  Legacy flow references were already protected in 16.8.0; retention need not remain disabled between releases.
- Plan for the database locks required by the DDL and establish a recovery point before migration.
  Record rollout checks and results in JEAP-7660.

## [16.8.0] - 2026-09-29

### Changed

- Widen the component page's deployment column, shorten the targets heading to "Staging-Ziele", and match SVG
  deployment label borders to their version line colors.
- Replace persisted version flows with deployment history grouped by component and version. Classify each new
  relevant deployment independently as NEW, RETRY, ROLLBACK or AD_HOC; historical deployments are not reclassified.
- Retain every explicit AutoStaging target per deployment. Missing or empty targets now mean no AutoStaging.
  Derive AutoStaging status from the latest start-stage request, excluding rollbacks, independently of its outcome.
- Replace flow lifecycle metrics with distinct successful start/end version counts, first-success staging latency
  and per-component AutoStaging status, derived directly from retained deployments. Remove flow type/state from
  component tables and expose deployment types and targets instead.
- V33 adds deployment staging fields and targets while retaining the legacy flow schema; existing deployments are not reclassified.

## [16.7.0] - 2026-09-23

### Added

- Add a read-only deployment-record resource under `/api/deployment-records`, with paginated search, AND-combined
  time, environment, system, component, version and stored Jira filters, configurable `deploymentlog-read` access
  protection, UUID-free complete deployment responses, validation errors and OpenAPI documentation.

### Fixed

- Retry deployment status updates once in a fresh transaction after the AWS JDBC Wrapper has successfully replaced a
  failed connection (`FailoverSuccessSQLException`, SQL state `08S02`), using the shared jEAP transaction-starter
  support. Page-generation failover detection now uses the same shared classifier.
- Make terminal deployment-metric persistence atomic so concurrent event handling and scheduled reconciliation cannot
  fail with duplicate-key errors for the same deployment and deployment type. Use targetless `ON CONFLICT DO NOTHING`
  for compatibility with PostgreSQL and H2 in PostgreSQL mode, and retain that mode in persistence slice tests.
- Reconcile tracked component pages against persisted flows so legacy `CODE` deployments without a flow no longer
  retain empty component pages.

## [16.6.0] - 2026-09-27

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.9.0 → 41.10.0 (minor)

## [16.5.0] - 2026-09-23

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.7.0 → 41.9.0 (minor)

## [16.4.1] - 2026-09-22

### Fixed

- Persist terminal deployment metric events after the deployment-state commit and expose their cumulative database
  totals from every service instance, so a metric-write failure cannot roll back the deployment and counts survive
  restarts, replica changes and deployment-data retention without depending on Prometheus created-timestamp support.
  A periodic reconciliation covers missed writes and rolling upgrades, while retained events restore the complete
  deployment meter family after data retention. Deployment and flow timer series retain their zero-baseline
  reconciliation.
- Treat an AWS JDBC Wrapper `FailoverSuccessSQLException` while preparing or running deployment-page generation as a
  recovered connection interruption: keep the generation request pending for the repair job and log it at info level
  instead of reporting an application error.

## [16.4.0] - 2026-09-18

### Fixed

- Generate and retain component pages only for components with at least one currently persisted `CODE` deployment.
  Housekeeping now reconciles a bounded batch of tracked component pages after data retention and removes obsolete
  Confluence pages without keeping a database transaction open during the Confluence request. Components that later
  receive another `CODE` deployment are recreated through the normal component-page generation flow.

## [16.3.0] - 2026-09-17

### Added

- Add a collapsed diagram above the component version-flow table to visualize deployments by stage and ordinal
  deployment time, including overlapping stage lanes and deployment status icons. The server-generated SVG is
  embedded through the Confluence HTML macro.
- Add the `deployment_type` label to deployment and flow metrics for filtering `CODE`, `CONFIG` and
  `INFRASTRUCTURE` deployments.

## [16.2.0] - 2026-09-17

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.5.1 → 41.7.0 (minor)

## [16.1.1] - 2026-09-17

### Fixed

- Include cancelled deployments in terminal deployment counters and duration metrics using
  `result="cancelled"`.

## [16.1.0] - 2026-09-16

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.3.0 → 41.5.1 (minor)

## [16.0.2] - 2026-09-16

### Fixed

- Log each distinct syntactically invalid Jira issue key only once per service instance instead of repeating the same
  warning whenever documentation generation scans historical changelogs.

## [16.0.1] - 2026-09-16

### Fixed

- Release legacy page-generation markers in bounded repair batches instead of running one correlated bulk update over
  the deployment history. This keeps the scheduled repair transaction short and limits newly admitted work to the
  configured repair window.
- Do not keep a database transaction open while reconciling the global Confluence structure. Tracking writes commit
  independently while the documentation-structure lock still serializes reconciliation across service instances.
- Recover an existing Confluence page by its space-wide unique title when its tracked id or expected parent lookup
  returns 404. The page is reused and moved instead of repeatedly attempting a duplicate create; an invisible title
  conflict now fails once with an actionable error.
## [16.0.0] - 2026-09-16 — Superseded by 16.0.1

> **Upgrade recommended:** Version 16.0.1 replaces this release. On large datasets, the first repair run in 16.0.0
> can execute an unbounded legacy-classification update, and structure recovery can repeatedly try to create an
> existing Confluence page.

> **WARNING — Breaking upgrade:** This release changes the checksum of V30. If the original V30 was already applied,
> complete the reviewed Flyway repair/migrate procedure below before deploying; `flyway migrate` alone will
> fail validation. When upgrading from V29 or earlier, historical pages deleted without a suppression marker may be
> recreated within the repair window (seven days by default).

### Changed

- Remove the historical deployment UPDATE from V30 to avoid a potentially long-running data update during startup.
  Historical missing pages now enter automatic repair within the configured age window (seven days by default),
  including pages previously deleted by housekeeping without a persisted suppression marker. Existing suppression
  and legacy-classification markers remain respected.

### Migration

- Run `flyway migrate` with this release's complete migration set and the target database/schema configuration before
  starting the upgraded service. For databases at V29 or earlier, V30 now only adds the page-generation columns.
  After a failed migration, first verify that schema and history agree and that V30 was fully rolled back.
- **Breaking migration checksum change:** if the original V30 was already applied successfully, `flyway migrate`
  alone fails validation. Back up the database and review the schema/history and all checksum differences first.
  Only if the expected V30 change is the sole mismatch, run `flyway repair` with the complete migration set from this
  release and the same database/schema configuration, then `flyway validate` and `flyway migrate`. Repair does not
  undo the original data update. Do not delete migration history or disable validation.

## [15.1.1] - 2026-09-15 — Superseded by 16.0.1

> **Upgrade recommended:** Version 16.0.1 replaces this release. Its V30 migration includes a potentially long-running
> historical data UPDATE that can cause database connection timeouts and prevent service startup. Follow the 16.0.0
> migration instructions above when upgrading.

### Added

- Prioritize live deployment pages over queued repair and batch work, with deduplication and configurable fairness.
- Persist page-generation requests across failures and restarts. Repair runs every ten minutes, discovers pages from
  the last seven days by default (previously one day), and keeps pending requests eligible regardless of age.
  Attempts rotate so failing pages cannot starve the backlog.

### Fixed

- Protect deployment API capacity with one asynchronous Docgen worker per instance and no generation transaction while
  waiting for documentation locks. A full Docgen queue no longer fails deployment or undeployment requests.
- Default lock-acquisition timeout to 30 seconds: defer repairable work without stack traces and report failures for
  operations without automatic repair.
- Prevent housekeeping from overwriting deployment updates, suppressing pending requests or recreating deliberately
  removed pages through stale repair tasks.
- Preserve concurrent refresh requests and retain data-retention refresh tasks until their page updates succeed.

## [15.1.0] - 2026-09-15

### Added

- Publish idempotent deployment and flow counters and duration timers through Micrometer and the existing Prometheus
  actuator endpoint. Reconstruct the current open-flow gauges from persistent flow data at startup and reconcile them
  periodically across service instances.

### Fixed

- Prevent `flow_open` reconciliation from double-applying concurrent local flow transitions, and restrict periodic
  database reconciliation to indexed `OPEN` flows instead of scanning the complete flow history.


## [15.0.0] - 2026-09-15

### Dependencies
- **net.javacrumbs.shedlock:shedlock-spring**: 7.10.0 → 7.10.1 (patch)
- **net.javacrumbs.shedlock:shedlock-provider-jdbc-template**: 7.10.0 → 7.10.1 (patch)
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 40.9.2 → 41.3.0 (major)

## [14.0.0] - 2026-09-09

### Added

- Add a tracked, idempotent Confluence hierarchy with `Changes`, `Systems`, `Stages`, optional system groups, and the
  per-system containers `Components (<System>)` and `Deployments (<System>)`.
- Generate one system-qualified page per component containing its newest version flows. The configurable display
  limit defaults to `50` and affects only Confluence output.
- Add Change View pages for active Jira projects and issues. Project activity defaults to 30 days; issue pages show
  all retained deployments and are linked from Jira through one stable remote link per issue.
- Extend the existing ShedLock-protected housekeeping with independently configurable Confluence-page cleanup and
  opt-in data retention. Retention removes expired `SUCCESS`, `FAILURE` and `CANCELLED` deployments and complete
  terminal flows while protecting `STARTED` deployments, open flows and current stage state; durable refresh tasks
  keep generated pages consistent.
- Add `POST /api/jobs/housekeeping`; the previous housekeeping endpoint remains compatible.

### Changed

- Move existing system, stage and deployment pages into the new hierarchy by persisted Confluence page id, preserving
  their children and history. Global stage histories now reside directly below `Stages`.
- Show stable flow types (`NEW`, `RETRY`, `ROLLBACK`, `AD_HOC`), Confluence deployment-status icons and page-id links;
  highlight `ABORTED` and `AD_HOC` rows and remove the separate evaluation column.
- Address systems by their unique case-insensitive names in the system-group API.
- Stop creating Jira remote links to individual deployment pages. Existing links remain untouched; repair now targets
  the stable DeploymentLog issue-page links.

### Fixed

- Serialize global structure reconciliation and per-system generation, repair and retention work with the appropriate
  ShedLocks to prevent duplicate tracking and conflicting page updates.
- Handle absent higher failed stages safely when rendering Jira project pages.
- Treat missing or invisible Jira issues as an expected remote-link outcome without recording an integration error or
  logging a stack trace.

### Migration

Flyway adds the structure, component, Jira project/issue and retention-refresh tracking tables, nullable parent page
references and a retention candidate index. It does not delete or backfill data, and no configuration change is
required. `root-page-id` must still reference the existing `Deployments` page. Run `POST /api/jobs/docgen` once for an
immediate full reconciliation; otherwise pages are adopted incrementally during normal generation.


## [13.1.0] - 2026-09-09

### Dependencies
- **net.javacrumbs.shedlock:shedlock-spring**: 7.10.0 → 7.10.1 (patch)
- **net.javacrumbs.shedlock:shedlock-provider-jdbc-template**: 7.10.0 → 7.10.1 (patch)
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 40.9.2 → 40.11.0 (minor)

## [13.0.0] - 2026-09-09

### Fixed

- Exclude deployments below the configured flow start stage from flow assignment instead of classifying them as
  `AD_HOC`.

### Migration

Flyway adds the structure, component, Jira project/issue and retention-refresh tracking tables, nullable parent page
references and a retention candidate index. It also resets existing flow assignments and flow records once while
preserving all deployment records. Existing deployments are not replayed; new flows start with the next eligible CODE
deployment. No configuration change is required. `root-page-id` must still reference the existing `Deployments` page.
Run `POST /api/jobs/docgen` once for an immediate full reconciliation; otherwise pages are adopted incrementally during
normal generation.

## [12.8.0] - 2026-09-09

### Fixed

- Return the last successful CODE deployment from the previous-version and previous-deployment endpoints, skipping
  CONFIG-only and INFRASTRUCTURE-only entries and undeployments while retaining legacy untyped deployments so
  rollback clients receive a valid image version.

## [12.7.0] - 2026-09-06

### Dependencies
- **net.javacrumbs.shedlock:shedlock-spring**: 7.9.0 → 7.10.0 (minor)
- **net.javacrumbs.shedlock:shedlock-provider-jdbc-template**: 7.9.0 → 7.10.0 (minor)
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 40.8.0 → 40.9.2 (minor)

## [12.6.0] - 2026-09-03

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 40.7.0 → 40.8.0 (minor)

## [12.5.0] - 2026-09-02

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 40.5.0 → 40.7.0 (minor)

## [12.4.0] - 2026-08-28

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 40.4.0 → 40.5.0 (minor)

## [12.3.0] - 2026-08-28

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 40.2.0 → 40.4.0 (minor)

## [12.2.0] - 2026-08-26

### Added

- Add the role-protected `/api/system-groups` administration API for creating, reading, renaming and deleting system
  groups and for assigning each system to at most one group. Group names are trimmed and case-insensitively unique;
  they have no application-defined length limit. Deleting a group keeps its systems and removes their assignments.
  Errors use Problem Details with stable error codes and do not expose internal exception messages.

### Migration

The Flyway migration creates the `system_group` table with a case-insensitive name uniqueness constraint and the
nullable, indexed `system.system_group_id` foreign key. Existing systems remain ungrouped. Deleting a group sets this
foreign key to `NULL` and never deletes a system. No application configuration is required to enable the administrative
API.

## [12.1.0] - 2026-08-26

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 40.1.0 → 40.2.0 (minor)

## [12.0.0] - 2026-08-25

### Added
- Add configurable start and default final environments for version flows.
- Add `jeap.deploymentlog.flow.enabled` (default `true`) and validate enabled flow stage configuration at startup.
- Accept optional `finalDeploymentEnvironments` when creating deployments.
- Persist CODE deployment flows and assign deployments idempotently using their business component version.
- Classify new flows deterministically as `NEW`, `RETRY`, `ROLLBACK`, or `AD_HOC`.
- Close flows at their effective target stage and abort older open version flows after a successful productive deployment.

### Changed
- **Breaking:** Require `componentVersion.committedAt` in the create-deployment API and database schema.
- Resolve final deployment environments only for CODE deployments while flow processing is enabled. Requests without
  deployment types remain valid and are stored without a flow.
- Validate at startup that at least one environment has `productive=true` whenever flow processing is enabled, also
  when an explicit default final deployment environment is configured.

### Migration

Before upgrading the DeploymentLog service to 12.0.0:

1. Update every deployment client and pipeline to provide the authoritative commit timestamp in
   `componentVersion.committedAt`. Clients participating in flow tracking must additionally send `CODE` in
   `deploymentTypes`; requests without `CODE` continue to be stored, but do not create or advance a flow. Deploy these
   client changes before upgrading the DeploymentLog service.
2. Check the existing database for component versions without a commit timestamp:

   ```sql
   SELECT id, component_id, version_name
   FROM component_version
   WHERE committed_at IS NULL;
   ```

3. If the query returns rows, determine their authoritative commit timestamps from the corresponding source-code
   repository or build metadata and update `component_version.committed_at` before starting 12.0.0. Do not derive the
   value from a deployment timestamp: `committed_at` is used as the functional age of a component version.
4. Verify that no null values remain:

   ```sql
   SELECT COUNT(*)
   FROM component_version
   WHERE committed_at IS NULL;
   ```
5. Ensure the database contains at least one productive environment (`productive=true`). If no explicit stages are
   configured, exactly one start environment (`development=true`) and exactly one productive environment are required
   as fallbacks. Explicit stages can be configured with `jeap.deploymentlog.flow.start-environment` and
   `jeap.deploymentlog.flow.default-final-deployment-environment`; both names must reference existing environments.
   An explicit final environment does not replace the requirement for at least one productive environment. Invalid
   enabled flow configuration aborts startup.
6. Plan an appropriate database maintenance window for large installations. The migrations add the flow schema, apply
   the `NOT NULL` constraint, and create a regular (non-concurrent) index on
   `component_version(component_id, committed_at)` during startup.

Version 12.0.0 rejects create-deployment requests without a valid `componentVersion.committedAt` with HTTP 400. Its
Flyway migration adds a `NOT NULL` constraint to `component_version.committed_at` and intentionally provides no
automatic fallback. The service upgrade fails during migration while historical null values remain. The feature flag
`jeap.deploymentlog.flow.enabled=false` disables only flow creation, assignment, lifecycle processing, and flow-stage
startup validation; it does not disable the API requirement or any Flyway migration.

The migration does not create flows for historical deployments. Deployments recorded while flow processing is
disabled also remain without a flow after the feature is enabled; there is no automatic backfill. Keep such a
transition period short or pause CODE deployments until flow processing is enabled.

## [11.1.0] - 2026-08-24

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 40.0.0 → 40.1.0 (minor)

## [11.0.1] - 2026-08-21

### Fixed

- Confluence page updates no longer discard a concurrent modification when confluence rejects the update with a
  version conflict (HTTP 409). Previously the already rendered content was written again with an incremented version
  number, which silently overwrote the change of the concurrent writer. The content is now rendered again from the
  current state before the update is retried (`ConfluenceAdapter.addOrUpdatePageUnderAncestor` now takes a content
  supplier), and `movePage` keeps the content the concurrent writer stored.
- `GET /api/deployment/{id}` returned the label of a deployment link as its url, because `LinkDto.allOf` mapped the
  label into both fields. The url of the link is returned now.
- The docgen lock is now kept alive while the docgen run is in progress instead of expiring after a fixed minute. A
  run retrying on conflicts can take longer than that, in which case the lock expired and a second run for the same
  system started concurrently - causing exactly the page conflicts that made the run slow in the first place.

## [11.0.0] - 2026-08-21

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 39.5.0 → 40.0.0 (major)

## [10.2.0] - 2026-08-19

### Added
- Add `CANCELLED` as a terminal deployment state.

## [10.1.0] - 2026-08-19

### Dependencies
- **net.javacrumbs.shedlock:shedlock-spring**: 7.8.0 → 7.9.0 (minor)
- **net.javacrumbs.shedlock:shedlock-provider-jdbc-template**: 7.8.0 → 7.9.0 (minor)
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 39.0.1 → 39.5.0 (minor)

## [10.0.0] - 2026-08-16

### Dependencies
- **net.javacrumbs.shedlock:shedlock-spring**: 7.7.0 → 7.8.0 (minor)
- **net.javacrumbs.shedlock:shedlock-provider-jdbc-template**: 7.7.0 → 7.8.0 (minor)
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 38.6.0 → 39.0.1 (major)

## [9.5.0] - 2026-08-13

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 38.5.0 → 38.6.0 (minor)

## [9.4.0] - 2026-08-12

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 38.3.0 → 38.5.0 (minor)

## [9.3.0] - 2026-08-11

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 38.2.0 → 38.3.0 (minor)

## [9.2.0] - 2026-08-10

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 38.1.0 → 38.2.0 (minor)

## [9.1.0] - 2026-08-05

### Dependencies
- Updated dependencies

## [9.0.1] - 2026-08-02

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 38.0.0 → 38.0.1 (patch)

## [9.0.0] - 2026-07-29

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 37.6.0 → 38.0.0 (major)

## [8.3.0] - 2026-07-26

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 37.4.0 → 37.6.0 (minor)

## [8.2.0] - 2026-07-23

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 37.2.0 → 37.4.0 (minor)

## [8.1.0] - 2026-07-22

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 37.0.0 → 37.2.0 (minor)

## [8.0.0] - 2026-07-21

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 36.10.0 → 37.0.0 (major)

## [7.6.0] - 2026-07-18

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 36.9.0 → 36.10.0 (minor)

## [7.5.0] - 2026-07-15

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 36.7.0 → 36.9.0 (minor)
- **org.sahli.asciidoc.confluence.publisher:asciidoc-confluence-publisher-client**: 0.34.0 → 0.35.0 (minor)

## [7.4.0] - 2026-07-14

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 36.3.1 → 36.7.0 (minor)

## [7.3.0] - 2026-07-10

### Changed
- Ready-for-deploy check: jira issues that cannot be resolved (issue does not exist, project not visible, or key not a
  valid jira issue key) now yield a `WARNING` check result with a diagnostic message instead of an unhandled exception
  (HTTP 500). `DeploymentCheckResultDto` additionally reports `issuesWithoutLabel`, `issuesNotFound` and
  `projectsNotVisible` (backward compatible).
- Jira search: issue keys are validated, normalized and quoted in the JQL query (keys like `AND-1` no longer break the
  query), searches are chunked (previously more than 50 issues were silently not checked).
- If jira is unavailable or rejects the deployment log service itself (e.g. invalid credentials), the deployment API
  returns HTTP 503 with a meaningful message instead of passing the jira status through, and logs at ERROR level.
- New optional configuration property `jeap.deploymentlog.jira.retry-delay-ms` (default 2000).

## [7.2.0] - 2026-07-08

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 36.2.0 → 36.3.1 (minor)

## [7.1.0] - 2026-07-06

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 36.1.0 → 36.2.0 (minor)

## [7.0.0] - 2026-06-30

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 35.11.1 → 36.1.0 (major)

## [6.0.0] - 2026-06-29

### Dependencies
- **net.javacrumbs.shedlock:shedlock-spring**: 4.33.0 → 7.7.0 (major)
- **net.javacrumbs.shedlock:shedlock-provider-jdbc-template**: 4.33.0 → 7.7.0 (major)
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 35.11.0 → 35.11.1 (patch)
- **org.sahli.asciidoc.confluence.publisher:asciidoc-confluence-publisher-client**: 0.33.0 → 0.34.0 (minor)

## [5.5.0] - 2026-06-23

### Changed

- Update parent from 35.6.0 to 35.11.0

## [5.4.0] - 2026-06-12

### Changed

- Update parent from 35.3.0 to 35.6.0

## [5.3.0] - 2026-06-09

### Fixed

- Fix deployment page generation failing with `NotFoundException` after the asciidoc-confluence-publisher-client
  0.33.0 upgrade. The root deployments page is now taken directly from the configured root page id instead of
  being looked up by title (the 0.33.0 `getPageByTitle` filters by ancestor and can no longer perform a
  title-only lookup). **Config change:** replace
  `jeap.deploymentlog.documentation-generator.confluence.deployments-page-name` with
  `jeap.deploymentlog.documentation-generator.confluence.root-page-id`.

## [5.2.0] - 2026-06-09

### Changed

- Update asciidoc-confluence-publisher-client from 0.12.0 to 0.33.0 and adapt the publisher usage to the changed API (
  `ConfluenceRestClient` -> `ConfluenceRestV1Client`, additional parameters on `getPageByTitle` and `updatePage`)

## [5.1.0] - 2026-06-04

### Changed

- Update parent from 35.0.0 to 35.3.0

## [5.0.0] - 2026-05-28

### Changed

- Official release with spring boot 4

## [3.26.0] - 2026-04-16

### Changed

- Update parent from 33.2.0 to 33.3.0

## [3.25.0] - 2026-04-13

### Changed

- Update parent from 33.1.1 to 33.2.0

## [3.24.0] - 2026-04-09

### Changed

- Update parent from 33.1.0 to 33.1.1

## [3.23.0] - 2026-04-09

### Changed

- Update parent from 33.0.0 to 33.1.0

## [3.22.0] - 2026-04-02

### Changed

- Update parent from 32.0.0 to 33.0.0

## [3.21.0] - 2026-03-31

### Changed

- Update parent from 31.5.0 to 32.0.0

## [3.20.0] - 2026-03-26

### Changed

- Update parent from 31.4.0 to 31.5.0

## [3.19.0] - 2026-03-23

### Changed

- Update parent from 31.0.0 to 31.4.0

## [3.18.0] - 2026-03-12

### Changed

- Update parent from 30.20.0 to 31.0.0

## [3.17.0] - 2026-03-10

### Changed

- Update parent from 30.19.0 to 30.20.0

## [3.16.0] - 2026-03-05

### Changed

- Update parent from 30.18.0 to 30.19.0

## [3.15.0] - 2026-03-02

### Changed

- Update parent from 30.15.0 to 30.18.0

## [3.14.0] - 2026-01-28

### Changed

- Update parent from 30.14.0 to 30.15.0

## [3.13.0] - 2026-01-26

### Changed

- Update parent from 30.8.0 to 30.14.0

## [3.12.0] - 2026-01-14

### Changed

- Update parent from 30.7.0 to 30.8.0

## [3.11.0] - 2026-01-07

### Changed

- Update parent from 30.6.0 to 30.7.0

## [3.10.0] - 2025-12-23

### Changed

- Update parent from 30.5.0 to 30.6.0

## [3.9.0] - 2025-12-19

### Changed

- Update parent from 30.4.0 to 30.5.0

## [3.8.0] - 2025-12-17

### Changed

- Update parent from 30.3.0 to 30.4.0

## [3.7.0] - 2025-12-16

### Changed

- Update parent from 30.2.0 to 30.3.0

## [3.6.0] - 2025-12-08

### Changed

- Update parent from 30.1.0 to 30.2.0

## [3.5.0] - 2025-12-05

### Changed

- Update parent from 30.0.0 to 30.1.0

## [3.4.0] - 2025-12-03

### Changed

- Update parent from 29.4.0 to 30.0.0

## [3.3.0] - 2025-12-02

### Changed

- Update parent from 29.2.0 to 29.4.0

## [3.2.0] - 2025-11-28

### Changed

- Update parent from 28.3.0 to 29.2.0

## [3.1.0] - 2025-11-14

### Changed

- Update parent from 27.4.0 to 28.3.0

## [3.0.1] - 2025-11-07

### Changed

- Remove webflux test dependencies

## [3.0.0] - 2025-11-06

### Changed

-  Breaking Change
    - **Removed** the PostgreSQL `afterMigrate` script (previously required only for Cloud Foundry).
    - **Updated** Flyway migration path to `db/migration`.
    - **Cloud Foundry deployments are no longer supported** starting with this version.

## [2.21.1] - 2025-10-24

### Fixed

- Properly handle not found pages in Confluence when moving pages

## [2.21.0] - 2025-10-14

### Changed

- Show only code deployments in the environment overview page

## [2.20.0] - 2025-10-03

### Changed

- Update parent from 27.3.0 to 27.4.0

## [2.19.0] - 2025-09-29

### Changed

- Update parent from 27.2.0 to 27.3.0

## [2.18.0] - 2025-09-19

### Changed

- Update parent from 27.1.1 to 27.2.0

## [2.17.0] - 2025-09-11

### Changed

- Update parent from 26.76.0 to 27.1.1

## [2.16.0] - 2025-09-02

### Changed

- Update parent from 26.75.1 to 26.76.0

## [2.15.0] - 2025-08-29

### Changed

- Update parent from 26.74.0 to 26.75.1

## [2.14.0] - 2025-08-26

### Changed

- Update parent from 26.72.0 to 26.74.0

## [2.13.0] - 2025-08-12

### Changed

- Clean up of deployment states where deployment type is INFRASTRUCTURE or CONFIG. 

## [2.12.1] - 2025-08-11

### Changed

- The system view in the component table now displays the latest version per environment for all deployments, except those classified as CONFIG or INFRASTRUCTURE.
This ensures that all relevant non-classified changes are visible, not just CODE deployments.

## [2.12.0] - 2025-08-07

### Changed

- The table system view, which shows the latest version of each component per environment, only shows code changes and no longer infrastructure or config changes.

## [2.11.0] - 2025-08-05

### Changed

- Update parent from 26.71.0 to 26.72.0

## [2.10.0] - 2025-07-25

### Changed

- Update parent from 26.68.0 to 26.71.0

## [2.9.1] - 2025-07-16

### Fixed

- Avoid LazyInitializationException when generating deployment pages

## [2.9.0] - 2025-07-08

### Changed

- Update parent from 26.67.0 to 26.68.0

## [2.8.0] - 2025-07-04

### Changed

- Update parent from 26.63.0 to 26.67.0

## [2.7.0] - 2025-06-19

### Changed

- Add `deploymentType` attribute to the `deployment` entity to categorize deployments by type (code, config, infrastructure)
- Update parent from 26.61.0 to 26.63.0

## [2.6.0] - 2025-06-17

### Changed

- Update parent from 26.57.0 to 26.61.0

## [2.5.0] - 2025-06-13

### Changed

- Update parent from 26.55.0 to 26.57.0

## [2.4.0] - 2025-06-06

### Changed

- Update parent from 26.43.2 to 26.55.0

## [2.3.0] - 2025-04-15

### Changed

- Update parent from 26.42.0 to 26.43.2

## [2.2.0] - 2025-04-01

### Changed

- Update parent from 26.33.0 to 26.42.0

## [2.1.0] - 2025-03-06

### Changed

- Update parent from 26.24.2 to 26.33.0

## [2.0.0] - 2025-02-26

### Changed
- **BREAKING** - Removed default values for the following Spring properties:
  - `jeap.deploymentlog.jira.app-id`
  - `jeap.deploymentlog.jira.url`
  - `jeap.deploymentlog.documentation.root-url`

## [1.56.0] - 2025-02-13

### Changed

- Update parent from 26.23.0 to 26.24.2
- Disable license plugins for service instances

## [1.55.1] - 2025-02-11

### Changed

- Publish to maven central

## [1.55.0] - 2025-02-10

### Changed

- Update parent from 26.22.3 to 26.23.0

## [1.54.0] - 2025-02-03

### Changed

- Prepare repository for Open Source distribution

## [1.53.3] - 2025-01-23

### Fixed

- Fix template and lock name for undeployments

### Changed

- Update the rest endpoint to generate all pages for a system for a year

## [1.53.2] - 2025-01-23

### Fixed

- If regenerating confluence page for a system, render undeployments as UndeploymentLetter 

## [1.53.1] - 2025-01-23

### Fixed

- Update the PageId in the database if the DeploymentLetterPage updated in confluence

## [1.53.0] - 2025-01-23

### Changed

- Add new rest endpoint to repair jira links to deployment letters for a system

## [1.52.0] - 2025-01-20

### Changed

- System Service: search for system by name is case-insensitive

## [1.51.1] - 2025-01-15

### Fixed

- Fix System not found by alias for previous and current version checks

## [1.51.0] - 2025-01-14

### Changed

- Added the module jeap-deploymentlog-service-instance which will instantiate a jEAP deploymentlog service instance when used as parent project.
- Update parent from 26.21.1 to 26.22.3.

## [1.50.0] - 2024-12-19

### Changed

- Update parent from 26.17.0 to 26.21.1

## [1.49.0] - 2024-12-02

### Changed

- Update parent from 26.6.1 to 26.17.0
- 
### Added

- new function to merge two existing systems

## [1.48.0] - 2024-11-05

### Changed

- Update parent from 26.5.0 to 26.6.1

### Added

- New SystemAlias entity to support systems with multiple names

## [1.47.0] - 2024-10-31

### Changed

- Update parent from 26.4.0 to 26.5.0

## [1.46.0] - 2024-10-17

### Changed

- Update parent from 26.3.0 to 26.4.0

## [1.45.0] - 2024-09-25

### Changed

- Add references, link build jobs using reference if found

## [1.44.0] - 2024-09-20

### Changed

- Update parent from 26.0.0 to 26.3.0

## [1.43.0] - 2024-09-06

### Changed

- Update parent from 25.4.0 to 26.0.0

## [1.42.0] - 2024-08-22

### Changed

- Update parent from 25.1.0 to 25.4.0

## [1.41.0] - 2024-07-29

### Changed

- Update parent from 24.5.0 to 25.1.0

## [1.40.1] - 2024-07-18

### Changed

- Add flyway postgres dependency

## [1.40.0] - 2024-07-16

### Changed

- Update parent from 23.22.1 to 24.5.0

## [1.39.0] - 2024-06-21

### Changed

- Fixed exception on get /api/system/{systemName} 
- Upgraded jEAP parent to 23.22.1

## [1.38.1] - 2024-05-30

### Changed

- Add primary keys to tables without PK as a preparation for data replication to AWS

## [1.38.0] - 2024-03-28

### Changed

- Update parent from 23.10.4 to 23.12.0

## [1.37.0] - 2024-03-14

### Changed

- Update parent from 23.10.1 to 23.10.4

## [1.36.0] - 2024-03-06

### Added

- Support adding properties to a deployment, and render properties on the deployment letter page

## [1.35.0] - 2024-03-05

### Added
- New API operation: Get previous deployment of component of system on environment that is different to the version param

## [1.34.0] - 2024-03-05

### Changed

- Updated jeap parent from 23.0.0 to 23.10.0
- Switched from WebClient to RestClient, removed reactive dependencies in application (still using WebTestClient in tests, though)

## [1.33.0] - 2024-02-05

### Changed

- Update parent from 22.5.0 to 23.0.0

## [1.32.0] - 2024-01-25

### Changed

- Update parent from 22.4.0 to 22.5.0

## [1.31.0] - 2024-01-25

### Changed

- Update parent from 22.2.3 to 22.4.0

## [1.30.0] - 2024-01-23

### Changed

- Update parent from 22.1.0 to 22.2.3

## [1.29.0] - 2024-01-16

### Changed

- Update parent from 22.0.0 to 22.1.0

## [1.28.0] - 2024-01-03

### Changed

- Update parent from 21.2.0 to 22.0.0
- remove bootstrap configuration

## [1.27.1] - 2024-01-05

### Added

- Add job resource to generate pages for a system

## [1.27.0] - 2023-12-15

### Changed

- Add API resource for deployed components on an environment
- Update parent from 21.0.0 to 21.2.0

## [1.26.0] - 2023-11-22

### Changed

- Update parent from 20.6.0 to 21.0.0

## [1.25.0] - 2023-10-30

### Changed

- Updated links and information in OpenApi configuration

## [1.24.0] - 2023-09-21

### Changed

- Update parent from 20.0.0 to 20.6.0
- Added new undeployment feature: 
  - Components undeployments can be notified and they will be accordingly registered in the database
  - Confluence pages will be updated

## [1.23.1] - 2023-08-24

### Changed

- Fix time zone issues: Wrong time zone mapped by Hibernate 6 for existing entities

## [1.23.0] - 2023-08-16

### Changed

- Update parent from 19.17.0 to 20.0.0 (Spring Boot 3)
- Spring Boot 3 Migration

## [1.22.0] - 2023-08-09

### Changed

- Update parent from 19.16.1 to 19.17.0

## [1.21.0] - 2023-08-08

### Changed

- Update parent from 19.12.2 to 19.16.1

## [1.20.0] - 2023-06-19

### Changed

- Update parent from 19.12.1 to 19.12.2

### Added

- Deployment History Overview Page: overview of all deployments by environment

## [1.19.0] - 2023-05-30

### Changed

- Update parent from 19.10.1 to 19.12.1

## [1.18.0] - 2023-04-21

### Changed

- Update parent from 19.2.0 to 19.10.1

## [1.17.1] - 2023-02-24

### Changed

- Improve logging on confluence post errors for blogposts: Return error message & status code, log warning

## [1.17.0] - 2023-02-21

### Changed

- Update parent from 19.0.0 to 19.2.0

## [1.16.0] - 2023-02-14

### Added

- Add new Confluence custom rest client to create blogpost

## [1.15.0] - 2023-02-01

### Added

- DeploymentTarget to deployment entity to store the platform used for the deployment

### Changed

- Update jeap-spring-boot-parent from 18.4.0 to 19.0.0

## [1.14.0] - 2022-12-02

### Added

- Add new service to check the labels of issues in jira when creating a new deployment
- Add the jira issue number in white text to be able to search it in confluence

### Changed

- Refactoring jira adapter

## [1.13.0] - 2022-11-25

### Changed

- Add jira api to update issues with confluence link

## [1.12.0] - 2022-11-18

### Changed

- Update parent from 18.3.0 to 18.4.0
- Add new ArtifactVersion entity

## [1.11.0] - 2022-11-15

### Changed

- Update parent from 18.2.0 to 18.3.0
- Add attribute remedyChangeId to deployment entity

## [1.10.1] - 2022-11-09

### Fixed

- Swagger documentation for the DeploymentDocController

## [1.10.0] - 2022-11-08

### Added

- Rest controller that redirects from the external id of a deployment to the deployment page
- Indicate first deployment in change log on the confluence page 
- Rest method to retrieve the previous installed version of an environment

## [1.9.1] - 2022-11-03

### Changed

- Add missing retry annotation

## [1.9.0] - 2022-11-01

### Added

- Retry with sleep on Confluence connection timeouts

## [1.8.0] - 2022-10-31

### Changed

- Update parent from 18.1.0 to 18.2.0

## [1.7.0] - 2022-10-26

### Changed

- Ensure doc gen is not running concurrently on multiple nodes

## [1.6.1] - 2022-10-25

### Changed

- Set SecurityFilterChain bean to the same order as the deprecated WebSecurityConfigurerAdapter was before.
- Retry on confluence page update conflict

## [1.6.0] - 2022-10-04

### Changed

- Update parent from 17.3.0 to 18.0.0 (spring boot 2.7)

## [1.5.0] - 2022-09-21

### Changed

- Update parent from 17.2.2 to 17.3.0

## [1.4.0] - 2022-09-13

### Changed

- Update parent from 17.0.0 to 17.2.2

## [1.3.0] - 2022-07-12

### Changed

- Generate deployment page title with sortable date prefix

## [1.2.7] - 2022-05-11

### Changed

- Sort components by name on systempage

## [1.2.6] - 2022-05-09

### Fixed

- Improved transaction handling / JPA model to avoid out-of-memory situations

## [1.2.5] - 2022-05-06

### Changed

- Reverted transactional annotation on generatorservice due to OOM issues

## [1.2.4] - 2022-05-06

### Changed

- Add REST enpoints to generate single deployment pages and to trigger housekeeping

## [1.2.3] - 2022-05-05

### Changed

- Apply deployment page limit for nonprod environments per environment and not over all envs
- Make sure to keep last deployment page, and all pages up to the last succesful deployment
- Re-generate deployment history page after deployment page housekeeping to avoid dead links

## [1.2.2] - 2022-04-05

### Fixed

- Remove is_snapshot column from component_version as it is unused and can lead to not-null constraint violations

## [1.2.1] - 2022-03-21

### Fixed

- Fix system component state legend color

## [1.2.0] - 2022-03-18

### Changed

- Ignore dev envs in stage coloring
- Misses next stage: yellow color
- Make confluence page delete idempotent

## [1.1.1] - 2022-03-17

### Changed

- Upgrade to latest jeap parent

## [1.0.1] - 2022-03-15

### Changed

- Fix some minor findings

## [1.0.0] - 2022-03-10

### Changed

- Initial version
