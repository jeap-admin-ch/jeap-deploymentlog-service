# AGENTS.md

This file provides guidance to coding agents when working with code in this repository.

## What this is

`jeap-deploymentlog-service` is a jEAP product (reusable microservice): it records the deployments of components
across stages, and documents them for readers - as Confluence pages, and through the read-only docs API and a webhook
for the jEAP Doc Service, which is replacing Confluence. Instances do not run this repository: they take
`jeap-deploymentlog-service-instance` as their Maven parent and add their configuration. A runnable
`DeploymentLogApplication` exists in the web module as a default and test entry point. See `README.md` and
[Architecture](docs/architecture.md).

The Maven parent is `jeap-spring-boot-parent`, which supplies most dependency versions and plugin configuration.

- **Spring Boot 4.x**: uses the `@AutoConfiguration` pattern (not legacy `spring.factories`).
- **Java 25**: required minimum version.

## Commands

Run from the repository root.

```bash
# Build everything (compile, unit and integration tests, install to local ~/.m2)
./mvnw install

# Build a module and its dependencies without tests
./mvnw -pl jeap-deploymentlog-docgen -am install -Dmaven.test.skip=true

# Unit tests (*Test) of one module; its dependencies must already be installed
./mvnw -pl jeap-deploymentlog-docgen test
./mvnw -pl jeap-deploymentlog-docgen test -Dtest=ConfluenceAdapterImplTest#movePage

# Integration tests (*IT) run in verify (failsafe), not in test; one of them:
./mvnw -pl jeap-deploymentlog-web verify -Dit.test=SystemsDocsApiIT -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false

# Set the version across all modules
./setPomVersions.sh x.y.z-SNAPSHOT
```

- `test` runs no integration test (`*IT`). Half of the web module's tests are integration tests.
- `-DskipTests` still runs the integration tests in this build; skip everything with `-Dmaven.test.skip=true`.
- Tests run against **H2 in-memory in PostgreSQL mode** (`jdbc:h2:mem:...;MODE=PostgreSQL`): no Docker or
  Testcontainers needed. Flyway migrations run against H2 in tests, so schema changes must stay PostgreSQL- and
  H2-compatible.

## Module architecture

Seven Maven modules in a clean-architecture layering (depend downward):

- **`jeap-deploymentlog-domain`**: domain model and repository **interfaces**. The domain classes are *also* the JPA
  `@Entity` classes (single model, no separate persistence DTOs). Aggregate roots: `Deployment` (central;
  `externalId`, `DeploymentState`, `DeploymentSequence`, links to `Environment`, `ComponentVersion`, `Changelog`),
  `System` (owns `Component`s), `Environment`. Page-tracking entities (`DeploymentPage`, `DeploymentListPage`,
  `SystemPage`, ...) record the state of the generated Confluence pages.
- **`jeap-deploymentlog-persistence`** (-> domain): repository **implementations**. Pattern: domain interface
  `XxxRepository` -> `XxxRepositoryImpl` wrapping a Spring Data `JpaXxxRepository`. Flyway migrations live in
  `src/main/resources/db/migration/`. `PersistenceConfiguration` is an `@AutoConfiguration` and provides the ShedLock
  JDBC `LockProvider`.
- **`jeap-deploymentlog-jira`**: standalone Jira REST client (`JiraWebClientImpl`) with retry; no domain or persistence
  dependency.
- **`jeap-deploymentlog-docgen`** (-> domain, persistence, jira): Confluence documentation generation. Read
  [its AGENTS.md](jeap-deploymentlog-docgen/AGENTS.md) before changing it.
- **`jeap-deploymentlog-web`** (-> persistence, docgen): REST controllers, the docs API, the Doc Service webhook,
  security, OpenAPI, the `@SpringBootApplication` entry point. Uses the jEAP starters (`security`,
  `monitoring`, `swagger`, `jeap-spring-boot-tx`). Read [its AGENTS.md](jeap-deploymentlog-web/AGENTS.md) before
  changing the docs API or the Doc Service integration.
- **`jeap-deploymentlog-service-instance`** (-> web): packaging only (a `pom` with a single dependency, no source); the
  parent of every instance.
- **`jeap-deploymentlog-mcp`** (-> domain; web only in test scope): **opt-in** MCP server with read-only tools.
  Instances add it next to `-web`, so each instance decides whether to expose its deployment data to agents. Read
  [its AGENTS.md](jeap-deploymentlog-mcp/AGENTS.md) before changing it.

## Cross-cutting rules

- **The repository is published as open source** (`publiccode.yml`, `README.public.md`). Code, tests, docs and commit
  messages must not contain internal hostnames, customer or landscape names, credentials or personal data. Use
  invented names such as `orders` or `shipping` in examples and tests.
- **Jira issue keys are normalized** (trimmed, upper case) on write by `DeploymentService` and, for older rows, by
  migration V38. All queries on them (the deployment search, the Jira project and issue queries in
  `JpaDeploymentRepository`) compare the column itself against normalized values, so the index on
  `changelog_jira_issue(issue_key)` and the column statistics apply. Don't wrap the column in `upper(trim(...))`;
  normalize the parameter instead.
- **A write that changes a deployment's docs API payload must publish a `DeploymentPayloadsChangedEvent`** (domain),
  wherever it happens: the stored day tags of the docs API are updated from it. Details in the web module's
  AGENTS.md.
- **Systems are found by their exact name first**, then by the only system with that name ignoring case, then by
  alias (`SystemRepository.findByNameIgnoreCase`, `SystemService`). Two systems may have names that differ only in
  case; an ambiguous name raises `AmbiguousSystemNameException`, answered `409`.
- **No jEAP messaging:** the service uses no Kafka, inbox, outbox or jEAP error handling. Work happens in requests,
  in Spring `@Async` methods, on executors owned by single beans and in `@Scheduled` jobs: the docs API digests and
  indexes ([Docs API](docs/docs-api.md#conditional-requests)), the Confluence repair, housekeeping and metrics
  ([Operations](docs/operations.md#scheduled-jobs)). Jobs that must run on one instance at a time hold a ShedLock lock;
  `DocgenLocks` is an in-process mutex keyed by system name.

## Documentation targets

The documentation moves from Confluence to the jEAP Doc Service
([Configuration](docs/configuration.md#documentation-targets-confluence-and-the-doc-service)). Three independent
switches:

- `jeap.deploymentlog.documentation.confluence.enabled` (transitional, `DocumentationTargetProperties`): every public
  trigger of `DocgenAsyncService` and the Confluence parts of `SchedulingService` return early while it is off; data
  retention still runs. **A new Confluence trigger must check `confluenceDisabled()` too.**
- `jeap.deploymentlog.doc-service.webhook.enabled` (lasting, `DocServiceProperties`).
- `jeap.deploymentlog.documentation.links-target` (transitional, `confluence` or `doc-service`).

`DocumentationTargetsConfiguration` refuses combinations that cannot work. The webhook is in the web module; the links
and the Confluence side are in docgen, except the redirect of `DeploymentDocController` (web).

## Where to read before changing

- Modules, domain model, recording, asynchrony: [Architecture](docs/architecture.md).
- Properties and their defaults: [Configuration](docs/configuration.md).
- `/api/**` endpoints, status and error codes: [REST API](docs/rest-api.md).
- `/docs-api/**`, stored tags and indexes, the webhook: [Docs API](docs/docs-api.md) and the
  [web module's AGENTS.md](jeap-deploymentlog-web/AGENTS.md).
- Confluence pages, Jira links, renames and merges: [Documentation generation](docs/documentation-generation.md) and
  the [docgen module's AGENTS.md](jeap-deploymentlog-docgen/AGENTS.md).
- Scheduled jobs, metrics, manual triggers: [Operations](docs/operations.md).
- MCP tools and their security: [MCP Server](docs/mcp.md) and the
  [MCP module's AGENTS.md](jeap-deploymentlog-mcp/AGENTS.md).
- Setting up an instance: [Getting Started](docs/getting-started.md).

## License compliance

The build runs `org.honton.chas:license-maven-plugin` (`license:compliance`) and generates `THIRD-PARTY-LICENSES.md` via
the codehaus `license-maven-plugin`. After changing dependencies, run a full `./mvnw verify` to confirm the compliance
check passes; if new transitive dependencies appear, regenerate and commit `THIRD-PARTY-LICENSES.md` (it has its own
commit convention in history).

## Versioning

- Semantic Versioning; all changes documented in [CHANGELOG.md](./CHANGELOG.md) (Keep a Changelog format).
- `setPomVersions.sh` updates the version across all module POMs.
- When working on a feature branch, increase the version to `x.y.z-SNAPSHOT` in the POMs.
- When bumping the version, also update the changelog and the version and date in `publiccode.yml`.
- When the version on a feature branch has not yet been bumped compared to master, ask the user if a major, minor or
  patch version bump should be performed, and update the version accordingly.
