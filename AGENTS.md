# AGENTS.md

This file provides guidance to coding agents when working with code in this repository.

## What this is

`jeap-deploymentlog-service` is a jEAP **library** that traces microservice deployments
across stages and generates deployment documentation as Confluence pages. Downstream projects depend on
`jeap-deploymentlog-web` and add their own configuration/instance — they do not run this repo directly (a runnable
`DeploymentLogApplication` exists in the web module mainly as a default/test entry point). See `README.md`.

The Maven parent is `jeap-spring-boot-parent`, which
supplies most dependency versions and plugin config.

- **Spring Boot 4.x**: uses the `@AutoConfiguration` pattern (not legacy `spring.factories`)
- **Java 25**: required minimum version

## Commands

```bash
# Build everything (compile, test, install to local ~/.m2)
./mvnw install

# Build a module and its dependencies, skipping tests
./mvnw -pl jeap-deploymentlog-docgen -am install -Dmaven.test.skip=true

# Run all tests for one module (its deps must already be installed)
./mvnw -pl jeap-deploymentlog-docgen test

# Run a single test class / method
./mvnw -pl jeap-deploymentlog-docgen test -Dtest=ConfluenceAdapterImplTest
./mvnw -pl jeap-deploymentlog-docgen test -Dtest=ConfluenceAdapterImplTest#movePage

# Set the version across all modules (or use the /version-bump skill)
./setPomVersions.sh 3.20.0-SNAPSHOT
```

Tests run against **H2 in-memory in PostgreSQL mode** (`jdbc:h2:mem:...;MODE=PostgreSQL`) — no Docker/Testcontainers
needed. Flyway migrations run against H2 in tests, so schema changes must stay PostgreSQL/H2-compatible.

## Module architecture

Seven Maven modules in a clean-architecture layering (depend downward):

- **`jeap-deploymentlog-domain`** — Domain model + repository **interfaces**. Note: domain classes are *also* the JPA
  `@Entity` classes (single model, no separate persistence DTOs). Aggregate roots: `Deployment` (central; `externalId`,
  `DeploymentState` STARTED/SUCCESS/FAILURE, `DeploymentSequence` DEPLOYED/UNDEPLOYED, links to `Environment`/
  `ComponentVersion`/`Changelog`), `System` (owns `Component`s), `Environment`. Page-tracking entities (
  `DeploymentPage`, `DeploymentListPage`, `SystemPage`, …) record generated-documentation state.
- **`jeap-deploymentlog-persistence`** (→ domain) — Repository **implementations**. Pattern: domain interface
  `XxxRepository` → impl `XxxRepositoryImpl` wrapping a Spring Data `JpaXxxRepository`. Flyway migrations live in
  `src/main/resources/db/migration/`. `PersistenceConfiguration` is an `@AutoConfiguration` and provides the ShedLock
  JDBC `LockProvider`.
- **`jeap-deploymentlog-jira`** — Standalone Jira REST client (`JiraWebClientImpl`) with retry; no domain/persistence
  dependency.
- **`jeap-deploymentlog-docgen`** (→ domain, persistence, jira) — Confluence documentation generation. See below.
- **`jeap-deploymentlog-web`** (→ persistence, docgen) — REST controllers, security, OpenAPI, the
  `@SpringBootApplication` entry point. Uses jEAP starters (`security`, `monitoring`, `swagger`, `jeap-spring-boot-tx`).
- **`jeap-deploymentlog-service-instance`** (→ web) — Packaging-only module (`pom.xml` with a single dependency, no
  source).
- **`jeap-deploymentlog-mcp`** (→ domain; web only in test scope) — **Opt-in** MCP server (`jeap-spring-boot-mcp-starter`)
  with the read-only tools `get_systems`, `get_components` (requires `systemName`, to keep results small),
  `get_deployed_version` and `find_deployments` (on top of the REST deployment search,
  `DeploymentService.searchDeployments`); instances add it next to `-web`. Kept out of
  `-web` and `-service-instance` so each instance decides whether to expose its deployment data to agents. The MCP
  endpoint is **open by design** (no authentication, no authorization): the module defaults
  `jeap.mcp.security.anonymous-access=true` and the tools are `@PreAuthorize("permitAll()")` (the starter fails the
  startup for tools without `@PreAuthorize`), so no token is needed, while the REST API stays on HTTP Basic auth.
  As every instance is an OAuth2 resource server (for the docs API), the MCP starter runs in OAuth mode: it needs
  `jeap.mcp.security.resource-uri`, publishes `/.well-known/oauth-protected-resource` and rejects an invalid token
  with 401. Server defaults come from `DeploymentLogMcpEnvironmentPostProcessor` (not `@PropertySource`: Spring AI picks
  its transport by a condition on `spring.ai.mcp.server.protocol`). Queries run in
  `@TransactionalReadReplica(timeoutString = QueryTimeouts.READ_TIMEOUT_SECONDS)` and map entities inside the
  transaction (tools run on a separate thread). Shared building blocks for new tools: `NameResolver` (stage, system,
  component lookup with agent-friendly errors), `ToolParameters`, `ResultPage` (offset paging; echoes the resolved
  filters once, and the entries leave out the fields they fix via `withoutFilteredFields`), `SourceProvider`.
  Business errors are `McpToolException` codes (`ToolErrorCodes`); DB failures map to `SOURCE_UNAVAILABLE`, query
  timeouts to `TIMEOUT`. Default concurrency limits stay below the Hikari pool (10). Tool results are serialized by
  Spring AI itself: its tool callback keeps a `JsonHelper` instance in a static field, which wraps Spring AI's
  JVM-wide default `JsonMapper` (`JacksonUtils.getDefaultJsonMapper()`), not the application's, so `spring.jackson.*`
  has no effect on them: annotate the result records (`@JsonInclude(NON_NULL)`, no `null` in results; `ToolResultJsonTest`). A missing
  required tool parameter is rejected by the MCP SDK's schema validation before the tool runs (no error `code`). See
  `docs/mcp.md`.

Stored Jira issue keys are normalized (trimmed, upper case) on write by `DeploymentService` and, for older rows, by
migration V38; all queries on them (the deployment search, the Jira project/issue page queries in
`JpaDeploymentRepository`) compare the column itself against normalized values, so the index on
`changelog_jira_issue(issue_key)` and the column statistics apply. Don't wrap the column in `upper(trim(...))`;
normalize the parameter instead.

## Docs API

`jeap-deploymentlog-web`, package `web.api.docs`: the read-only `/docs-api/**` for the jEAP Doc Service (see
`docs/docs-api.md`). It falls through to the jEAP security starter's OAuth2 resource-server chain; every handler needs
`@RequiresDeploymentDocumentationRead` (semantic role `deployment-documentation` / `read`, checked by
`DocsApiRoleCoverageTest`), and `DocsApiConfiguration` fails the startup without
`jeap.security.oauth2.resourceserver.system-name` and `…authorization-server.issuer`. Every resource lives in
`DocsApiPaths`, and `docs/docs-api.md` must list exactly the published GET paths (`DocsApiOpenApiIT`). Reads go
through `DocsApiReader` (`@TransactionalReadReplica` + `@RetryOnDatabaseFailover` on each method, mapping inside the
transaction).

The deployment days' ETags are stored (`docs_deployment_digest`, `docs_deployment_day`, V39). A write that changes a
deployment payload must publish a `DeploymentPayloadsChangedEvent` (domain); `DeploymentDigestUpdater` queues the
affected deployments in `docs_digest_pending` before the commit, and `DeploymentDigestProcessor` computes the digests
after it, on its own thread, one run at a time across instances (ShedLock `docsApiDigests`); a failing batch is
processed entry by entry, and an entry failing in `DeploymentDigests.MAX_ATTEMPTS` runs is set aside until the next
start or the hourly retry of the set aside entries (`digest-set-aside-retry-interval`). Both background jobs (digests,
indexes) run on executors their beans own and close before the data source. The payload version is stored with the digests (`docs_digest_state`, one row seeded by V39 and locked while
deciding and processing): an instance of an older `PAYLOAD_VERSION`, or with another link configuration, neither
overwrites it nor processes the queue (`DeploymentDigests.computesTheDigests`); only `POST /api/jobs/docs-api/digests` (`queueAll`) overrides a newer state.
A start also queues the deployments whose `last_modified` differs from the one stored with their digest, and the days
whose count differs from their stored digests. A failed entry is retried with an exponential backoff
(`digest-retry-backoff`; `PT0.05S` in the web tests, so retrying tests poll `processScheduled`). Docs API bodies are
serialized by a `JsonMapper` of their own (`DocsApiEtagSupport`), not the application's. `deployment-days/{day}` is read live,
tag included; only the day index uses the stored day tags. The systems and Jira projects indexes are computed in the background by one instance
at a time (`DocsApiIndexes`, ShedLock `docsApiIndexes`, `DocsApiIndexComputation`) and served from
`docs_index_snapshot`; a missing, too old or foreign stored index (its fingerprint) is computed per request and cached
per instance (`DocsApiIndexCache`). They compute one system and one Jira project at a time and clear the persistence
context after each (`DocsApiIndexPersistenceContextIT`): computed in one persistence context, an index holds every code
deployment in memory until the transaction ends. The web tests switch the refresh off (`index-refresh-enabled: false`,
`index-cache-ttl: PT0S`), so the indexes follow a write at once; `DocsApiIndexRefreshIT` tests the refresh. Increase
`DeploymentDigests.PAYLOAD_VERSION` with every change to the deployment payload, so that the stored digests are
recomputed after the start; `DocsApiPayloadShapeTest` fails on a change of the payload's records, enums or of the serialized
bytes of the fixed samples in `DocsApiPayloadSamples` (e.g. a Jackson release serializing them differently, or a new
Jackson annotation) until the version and its expected shape are updated (the shape is also part of the fingerprint).
A Jackson release that serializes the samples as before changes nothing; fill new payload fields in the samples. Web tests wait for the queue with `DocsApiTestBase.awaitDigests()`.

## Doc Service target

The documentation moves from Confluence to the jEAP Doc Service (`docs/configuration.md`, "Documentation targets").
Three independent switches: `jeap.deploymentlog.documentation.confluence.enabled` (transitional,
`DocumentationTargetProperties`; every public trigger of `DocgenAsyncService` and the Confluence parts of
`SchedulingService` return early while it is off, data retention still runs), `jeap.deploymentlog.doc-service.webhook.enabled`
(lasting, `DocServiceProperties`) and `jeap.deploymentlog.documentation.links-target` (transitional, `confluence` /
`doc-service`). `DocumentationTargetsConfiguration` refuses combinations that cannot work. A new Confluence trigger
must check `confluenceDisabled()` too.

- **Webhook** (`-web`, package `web.docservice`, only with the switch on): `DeploymentService` publishes a
  `DeploymentRecordedEvent` (started, undeployment started, finished); `DocServiceWebhookListener` handles it
  `AFTER_COMMIT` (with `fallbackExecution`) on a single-thread executor that is deliberately not a bean (an executor
  bean makes Spring Boot drop its application task executor), reads it on the primary (`RecordedDeploymentReader`,
  the ETag via `DeploymentDigests.payloadWithEtag`, unquoted) and posts `DocServiceWebhookPayload`. Its field names
  are the contract with the Doc Service's `DeploymentLogWebhookDto`. Never retried, never thrown: the Doc Service's
  import catches up.
- **Links** (`links-target: doc-service`): `DeploymentDocController` redirects to `DocServiceLinks.deploymentDetailsUrl`
  (existence checked on the primary, `DeploymentService.isRecorded`); `JiraIssuePageGenerator` writes no Confluence
  link; `JiraRemoteLinkWriter` writes the Doc Service issue link after a started deployment, under the same `globalId`
  as the Confluence link, and stores the last written URL (`jira_issue_remote_link`, V41). `DocServiceLinks.slug` and
  `queryValue` must match the Doc Service's slug and query encoding exactly.
- Web tests stub the webhook with `DocServiceWebhookStub` and replace `JeapOAuth2RestClientBuilderFactory` with
  `@TestBean` (the client is built at bean creation, before a `@BeforeEach` stubbing would run).

This service is **request-driven only** — it does *not* use jEAP messaging/Kafka/inbox/outbox/error-handling. Asynchrony
is plain Spring `@Async` + ShedLock + an in-process `DocgenLocks` mutex keyed by system name.

## Documentation generation flow (the core feature)

1. A deployment arrives via `DeploymentController` (`PUT /api/deployment/{id}`, role `deploymentlog-write`), persisted
   by `DeploymentService`.
2. `DocgenAsyncService` (`@Async`) is triggered to generate/refresh Confluence pages for the deployment, the system,
   undeployments, and deployment-list pages. Errors increment the `deploymentlog.docgen.deploymentpages.error` counter
   rather than failing the request.
3. `DocumentationGenerator` renders content with Thymeleaf (`TemplateRenderer`), publishes via `ConfluenceAdapter`, and
   links Jira issues via `JiraAdapter`.
4. `ConfluenceAdapter` (impl `ConfluenceAdapterImpl`, mock `ConfluenceAdapterMock`) wraps the
   `asciidoc-confluence-publisher-client` library. The interface carries a class-level
   `@Retryable(RequestFailedException, maxAttempts=4, exponential backoff)`. Confluence error handling is by HTTP status
   parsed out of the exception message string (e.g. `response: 404`, `response: 409`).
5. `SchedulingService` runs cron/ShedLock jobs: `generateMissingPages` (retry failures), `outdatedPageHousekeeping` (
   delete stale pages), and metrics (`deploymentlog.docgen.deploymentpages.lag`). The schedule is off by default (
   `jeap.deploymentlog.documentation-generator.scheduled.cron` defaults to `-`).

`JobsController` (`/api/jobs/docgen…`) exposes manual regeneration triggers (system, single deployment, all) for
dev/test.

## Confluence publisher dependency

`asciidoc-confluence-publisher-client` is pinned via the `asciidoc-confluence-publisher-client.version` property in the
root `pom.xml`. The client uses the Confluence **v1** REST API — use `ConfluenceRestV1Client` (not the V2 variant) to
stay on the same `/rest/api/content` endpoints the error-status string checks depend on.

## License compliance

The build runs `org.honton.chas:license-maven-plugin` (`license:compliance`) and generates `THIRD-PARTY-LICENSES.md` via
the codehaus `license-maven-plugin`. After changing dependencies, run a full `./mvnw verify` to confirm the compliance
check passes; if new transitive dependencies appear, regenerate and commit `THIRD-PARTY-LICENSES.md` (it has its own
commit convention in history).

## Versioning

- Semantic Versioning; all changes documented in [CHANGELOG.md](./CHANGELOG.md) (Keep a Changelog format).
- `setPomVersions.sh` updates the version across all module POMs.
- When working on a feature branch, increase the version to `x.y.z-SNAPSHOT` in the POMs.
- When bumping the version, also update the changelog, and updates version/date in `publiccode.yml`.
- When the version on a feature branch has not yet been bumped compared to master, ask the user if a major, minor or
  patch version bump should be performed, and update the version accordingly.
