# AGENTS.md: jeap-deploymentlog-web

Rules for the docs API (package `web.api.docs`) and the Doc Service webhook (package `web.docservice`). The contract
and the mechanics are in [Docs API](../docs/docs-api.md); read it before changing either.

## Docs API

- **Security:** `/docs-api/**` falls through to the jEAP security starter's OAuth2 resource-server chain. Every handler
  needs `@RequiresDeploymentDocumentationRead` (`DocsApiRoleCoverageTest`). `DocsApiConfiguration` fails the startup
  without `jeap.security.oauth2.resourceserver.system-name` and `...authorization-server.issuer`.
- **Paths:** every resource lives in `DocsApiPaths`. `docs/docs-api.md` must list exactly the published GET paths
  (`DocsApiOpenApiIT`).
- **Transactions:** reads go through `DocsApiReader`, with `@TransactionalReadReplica` and `@RetryOnDatabaseFailover`
  on each method, and map the entities inside the transaction.
- **Serialization:** docs API bodies are serialized by a `JsonMapper` of their own (`DocsApiEtagSupport`), not the
  application's. `spring.jackson.*` does not change them.
- **Payload changes:** a write that changes a deployment's payload must publish a `DeploymentPayloadsChangedEvent`.
  Increase `DeploymentDigests.PAYLOAD_VERSION` with every change to the payload, so the stored digests are recomputed
  after the start. `DocsApiPayloadShapeTest` fails on a change of the payload records, enums or the serialized bytes
  of the samples in `DocsApiPayloadSamples` until the version and its expected shape are updated. Fill new payload
  fields in the samples.
- **Digests:** `DeploymentDigestUpdater` queues the affected deployments in `docs_digest_pending` before the commit;
  `DeploymentDigestProcessor` computes them after it, one instance at a time (ShedLock `docsApiDigests`). An instance
  with an older `PAYLOAD_VERSION` or another link configuration must neither overwrite the stored state nor process
  the queue (`DeploymentDigests.computesTheDigests`). Only `POST /api/jobs/docs-api/digests` overrides a newer state.
- **Indexes:** the systems and Jira projects indexes are computed in the background (`DocsApiIndexes`, ShedLock
  `docsApiIndexes`) and served from `docs_index_snapshot`. `DocsApiIndexComputation` must compute one system and one
  Jira project at a time and clear the persistence context after each (`DocsApiIndexPersistenceContextIT`,
  `DocsApiIndexComputationTest`). In one persistence context, an index holds every code deployment in memory.
- **Version flows:** they list every code deployment of a system. Fetch whatever they show of a deployment in the
  query of `VersionDeploymentRepository.findAllVersions`, never lazily per deployment: one query per deployment makes
  a large system's request outlast its client (`DocsApiVersionFlowsQueriesIT` counts the statements with
  `StatementCounter`). The index refresh builds every system's version flows too.
- **Background executors:** the digest and index jobs run on executors their beans own, closed in `@PreDestroy`
  before the data source. `close()` waits only for the termination timeout (30 s), then interrupts and returns. So a
  job must also stop by itself: set a `stopping` flag in `@PreDestroy` first, and check it between batches, systems
  or projects (`DeploymentDigestProcessor`, `DocsApiIndexes`; `DocsApiIndexesTest`). A job still running when the
  data source closes fails, and leaves its ShedLock lock held until `lockAtMostFor`.

## Doc Service webhook

- `DocServiceWebhookListener` handles `DeploymentRecordedEvent` `AFTER_COMMIT` (with `fallbackExecution`) on a
  single-thread executor. The executor is deliberately not a bean: an executor bean makes Spring Boot drop its
  application task executor.
- It reads the deployment on the primary (`RecordedDeploymentReader`) and posts `DocServiceWebhookPayload`. The field
  names are the contract with the Doc Service's `DeploymentLogWebhookDto`; don't rename them.
- A failed post is never retried and never thrown: the Doc Service's import catches up.

## Tests

- The web tests switch the index refresh off (`index-refresh-enabled: false`, `index-cache-ttl: PT0S`), so the
  indexes follow a write at once. `DocsApiIndexRefreshIT` tests the refresh.
- Wait for the digest queue with `DocsApiTestBase.awaitDigests()`. The retry backoff is `PT0.05S` in the tests, so a
  test of a retry polls `processScheduled`.
- Stub the webhook with `DocServiceWebhookStub`. Replace `JeapOAuth2RestClientBuilderFactory` with `@TestBean`: the
  client is built at bean creation, before a `@BeforeEach` stubbing would run.
