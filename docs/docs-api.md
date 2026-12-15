# Docs API

The docs API is a read-only API for the [jEAP Doc Service](https://github.com/jeap-admin-ch/jeap-doc-service), which
generates the deployment documentation out of it. It is separate from the [REST API](rest-api.md) (`/api/**`) in every
respect that matters: its own root `/docs-api`, its own payloads, its own authentication and its own error format.
Nothing under `/api/**` is changed by it.

## Availability and access

The docs API is always available under `/docs-api`, without a setting to switch it on. It is served by the OAuth2
resource server of the jEAP security starter, which every instance must configure (see
[Configuration](configuration.md#docs-api-oauth2-resource-server)); without
`jeap.security.oauth2.resourceserver.system-name` and `…authorization-server.issuer` the application does not start.

Every resource requires a bearer token carrying the semantic role `deployment-documentation` / `read`, which resolves
to `<system-name>_@deployment-documentation_#read` with the configured system name.

| Request                                         | Answer                                           |
|-------------------------------------------------|--------------------------------------------------|
| No token, or an invalid one                     | `401`                                            |
| The HTTP basic credentials that open `/api/**`  | `401` - the docs API is not on that filter chain |
| A token without the role                        | `403`                                            |
| A token with `deployment-documentation` / `write` | `403` - the operation is part of the role      |
| The role issued for another system              | `403` - so is the system                         |

`401` and `403` are answered by the jEAP resource server, before the docs API's own handler runs, and therefore carry
no problem document.

## Resources

| Method and resource                                 | Content                                                                                          |
|-----------------------------------------------------|--------------------------------------------------------------------------------------------------|
| `GET /docs-api/environments`                        | Every environment in staging order, and the start and end stage of the version flows             |
| `GET /docs-api/systems`                             | Index: every system with group, aliases and components, and the tags of its two resources        |
| `GET /docs-api/systems/{system}/current-state`      | Per component and environment: the deployed version, its deployment and the drift marking        |
| `GET /docs-api/systems/{system}/version-flows`      | Every version of every component, with latency, Jira issues and deployments                      |
| `GET /docs-api/deployment-days?from=`               | Index: every day deployments started on, with the number of deployments and the tag of the day   |
| `GET /docs-api/deployment-days/{day}`               | Every deployment and undeployment started on the day, in full                                    |
| `GET /docs-api/deployments/{externalId}`            | One deployment or undeployment, in full                                                          |
| `GET /docs-api/jira-projects`                       | Index: every Jira project deployments name issues of, with the tag of its issues                 |
| `GET /docs-api/jira-projects/{project}/issues`      | Every issue of the project deployments name, with how far its code got                           |

The payloads are described in the OpenAPI group `DeploymentLog-Service-Docs-API` of the Swagger UI.

Rules that hold for every resource:

- **No display limits.** Unlike the generated Confluence pages, nothing is cut off: version flows list every version,
  the Jira resources every issue regardless of the change view activity period.
- **Times** are ISO 8601 date-times with the offset of Europe/Zurich, for example `2026-10-20T16:12:00+02:00`.
  Durations are ISO 8601 durations, for example `PT4H12M`.
- **Links to other resources** (`contentUrl`) are paths with the service's context path and without scheme and host,
  for example `/deploymentlog/docs-api/deployment-days/2026-10-20`; resolve them against the URL you called. They
  carry the service's own context path (`server.servlet.context-path`), never a prefix a gateway adds
  (`X-Forwarded-Prefix`), so that every instance and every request delivers the same links and entity tags.
- **Links to Jira and Remedy** are full URLs. A Jira issue URL is `null` without a configured
  `jeap.deploymentlog.jira.url`, a Remedy change URL `null` without
  `jeap.deploymentlog.documentation-generator.config.remedy-change-link-root-url`; the ID is delivered either way.
- **Absent values** are `null`, empty lists are `[]`.
- **Errors** are [RFC 9457](https://www.rfc-editor.org/rfc/rfc9457) problem documents
  (`application/problem+json`): `404` for an unknown system, day, deployment or Jira project, `409` for a system name
  that is ambiguous ignoring case, `400` for a parameter that is not a valid date.

### `GET /docs-api/environments`

```json
{
  "environments": [
    {"name": "DEV", "stagingOrder": 0, "development": true, "productive": false},
    {"name": "PROD", "stagingOrder": 2147483647, "development": false, "productive": true}
  ],
  "versionFlowStart": "DEV",
  "versionFlowEnd": "PROD"
}
```

`versionFlowStart` and `versionFlowEnd` are the stages configured for the deployment version history (see
[Configuration](configuration.md#deployment-version-history)), `null` when it is disabled
(`jeap.deploymentlog.flow.enabled: false`).

### `GET /docs-api/systems`

```json
{
  "systems": [
    {
      "name": "Autorisaziun",
      "group": null,
      "aliases": ["Autorisation"],
      "components": [{"name": "autorisaziun-permit-scs", "active": true}],
      "currentState": {"etag": "sha256:41ab…", "contentUrl": "/docs-api/systems/Autorisaziun/current-state"},
      "versionFlows": {"etag": "sha256:9c03…", "contentUrl": "/docs-api/systems/Autorisaziun/version-flows"}
    }
  ]
}
```

Systems and components are sorted by name. The `etag` of `currentState` and `versionFlows` is the `ETag` header the
resource answers with, without its quotes, so a consumer reads only the resources whose tag changed. To compute them,
the index builds both resources of every system: it costs as much as reading them all. It is therefore computed in
the background and served as stored, as is the Jira projects index, see [Stored indexes](#stored-indexes). An entry
may lag behind its resource by up to a refresh: the resource then answers with a newer tag than its entry, and the
index lists it after the next refresh.

### `GET /docs-api/systems/{system}/current-state`

`{system}` is matched by its exact name, then by name ignoring case, then by alias; the payload names the system by
its name. Two systems whose names differ only in case are each found by their own name; a name that matches several
of them ignoring case and none exactly is answered `409`.

```json
{
  "system": "Autorisaziun",
  "components": [
    {
      "name": "autorisaziun-permit-scs",
      "active": true,
      "environments": [
        {"environment": "DEV", "version": "1.1.0", "deployedAt": "2026-10-21T12:00:00+02:00",
         "externalId": "autorisaziun-permit-scs-DEV-42", "drift": "NONE"},
        {"environment": "PROD", "version": "1.0.0", "deployedAt": "2026-10-20T16:12:00+02:00",
         "externalId": "autorisaziun-permit-scs-PROD-41", "drift": "CONSISTENT"}
      ]
    }
  ]
}
```

An environment appears only while the component runs on it: an undeployed component has no entry there. Environments
are in staging order. `drift` is the marking of the system page in Confluence. Only non-development environments
are compared, each with the next non-development one:

| `drift`             | Meaning                                                                                       |
|---------------------|-----------------------------------------------------------------------------------------------|
| `CONSISTENT`        | Every non-development environment runs the same version                                       |
| `LOWER_NEXT_STAGE`  | The next environment runs a lower version: this version is not yet promoted                   |
| `MISSING_NEXT_STAGE`| The next environment does not run the component                                               |
| `NONE`              | Not marked: a development environment, the last one, or the next one runs the same or a higher version |

As on the Confluence system page, an environment the component does not run on is compared like a non-development
environment, even if it is one.

### `GET /docs-api/systems/{system}/version-flows`

```json
{
  "system": "Autorisaziun",
  "components": [
    {
      "name": "autorisaziun-permit-scs",
      "versions": [
        {
          "name": "1.0.0",
          "latestDeploymentAt": "2026-10-20T16:12:00+02:00",
          "latency": "PT4H12M",
          "jiraIssues": [{"key": "PROJ-1", "url": "https://jira.example.com/browse/PROJ-1"}],
          "deployments": [
            {"externalId": "autorisaziun-permit-scs-PROD-41", "environment": "PROD",
             "startedAt": "2026-10-20T16:12:00+02:00", "state": "SUCCESS", "stagingType": "FINAL",
             "finalDeploymentEnvironments": ["PROD"]}
          ]
        }
      ]
    }
  ]
}
```

Every component of the system, by name, and every version a code deployment (deployment type `CODE`, no
undeployment) brought to one of the stages of the version flows, latest deployment first.
`latency` is the time from the first successful deployment on `versionFlowStart` to the first successful one on
`versionFlowEnd` (see `environments`), `null` until the version reached both. `jiraIssues` are the issues of the versions' changelogs,
`deployments` those code deployments of the version, latest first. `stagingType` is `null` for a deployment that was not
classified. With the version history disabled (`jeap.deploymentlog.flow.enabled: false`), every component has no
versions, as on its Confluence page.

### `GET /docs-api/deployment-days?from=`

`from` is an optional ISO date (`2026-10-01`); without it, every day is listed.

```json
{
  "days": [
    {"day": "2026-10-20", "deployments": 14, "etag": "sha256:5d1e…",
     "contentUrl": "/docs-api/deployment-days/2026-10-20"}
  ]
}
```

A day is a calendar day in Europe/Zurich, the day a deployment's `startedAt` falls on; days without a deployment are
not listed. `etag` is the `ETag` header of the day, without its quotes, once the queue is processed. Unlike the other
indexes, these tags are stored rather than computed per request, see [Stored day tags](#stored-day-tags): right after
a write, an entry may lag behind its day, which then answers with a newer tag.

### `GET /docs-api/deployment-days/{day}`

`{day}` is an ISO date. The deployments are ordered by `startedAt`, then `externalId`, each exactly as
`deployments/{externalId}` delivers it. The day is read live, and so is its tag, computed over the tags of the
deployments it delivers; it answers 404 only if no deployment started on the day, even if the index does not list
the day yet.

```json
{
  "day": "2026-10-20",
  "deployments": [ { "externalId": "autorisaziun-permit-scs-PROD-41", "…": "…" } ]
}
```

### `GET /docs-api/deployments/{externalId}`

```json
{
  "externalId": "autorisaziun-permit-scs-PROD-41",
  "kind": "DEPLOYMENT",
  "state": "SUCCESS",
  "message": null,
  "startedAt": "2026-10-20T16:12:00+02:00",
  "endedAt": "2026-10-20T16:17:00+02:00",
  "startedBy": "jenkins",
  "system": "Autorisaziun",
  "component": "autorisaziun-permit-scs",
  "environment": "PROD",
  "sequence": "DEPLOYED",
  "deploymentTypes": ["CODE"],
  "stagingType": "FINAL",
  "finalDeploymentEnvironments": ["PROD"],
  "version": {
    "name": "1.0.0",
    "committedAt": "2026-10-19T09:00:00+02:00",
    "versionControlUrl": "https://git.example.com/autorisaziun-permit-scs",
    "deploymentUnit": {"type": "DOCKER_IMAGE", "coordinates": "registry.example.com/autorisaziun-permit-scs:1.0.0",
                       "artifactRepositoryUrl": "https://registry.example.com"}
  },
  "target": {"type": "AWS", "url": "https://console.example.com", "details": "eu-central-2"},
  "remedyChange": {"id": "CRQ000010381031", "url": "https://remedy.example.com/CRQ000010381031"},
  "links": [{"label": "Pipeline Run", "url": "https://ci.example.com/run/7"}],
  "properties": {"key": "value"},
  "references": ["https://git.example.com/autorisaziun-permit-scs@1.0.0"],
  "buildJobLinks": [{"label": "Build", "url": "https://ci.example.com/build/42"}],
  "changelog": {"comment": "…", "comparedToVersion": "0.9.0",
                "jiraIssues": [{"key": "PROJ-1", "url": "https://jira.example.com/browse/PROJ-1"}]},
  "etag": "sha256:9b1f…"
}
```

`kind` is `UNDEPLOYMENT` for a recorded undeployment (`sequence: UNDEPLOYED`). `buildJobLinks` are joined at read time
from the artifact versions (by the deployment unit's coordinates) and references (by the reference identifiers), so a
build job link published after the deployment shows as well. The body's `etag` is the `ETag` header without its quotes; it is
computed over the payload without it, so the same deployment carries the same tag inside a day.

### `GET /docs-api/jira-projects`

```json
{
  "projects": [
    {"key": "PROJ", "issues": 2, "etag": "sha256:77e0…", "contentUrl": "/docs-api/jira-projects/PROJ/issues"}
  ]
}
```

Every project with at least one issue a deployment's changelog names, regardless of when the deployment started.
`etag` is the `ETag` header of the project's issues, without its quotes; as for the systems, the index builds every
project's issues to compute it.

### `GET /docs-api/jira-projects/{project}/issues`

`{project}` is matched ignoring case and literally (`_` is no wildcard). A key that cannot be a Jira project key
(letters, digits and `_`, starting with a letter) is not found.

```json
{
  "project": "PROJ",
  "issues": [
    {
      "key": "PROJ-1",
      "url": "https://jira.example.com/browse/PROJ-1",
      "status": {"reached": "REF", "failedHigher": "ABN"},
      "latestDeployment": {"externalId": "autorisaziun-permit-scs-ABN-40", "startedAt": "2026-10-20T14:00:00+02:00"},
      "deployments": ["autorisaziun-permit-scs-DEV-38", "autorisaziun-permit-scs-REF-39", "autorisaziun-permit-scs-ABN-40"]
    }
  ]
}
```

Issues are ordered by number. `status` is computed from the code deployments naming the issue, as on the Confluence
Jira project page: `reached` is the highest stage one succeeded on, `failedHigher` the highest stage above it one
failed on; both `null` if there is none. `latestDeployment` and `deployments` (oldest first) count every deployment
naming the issue.

## Conditional requests

Every resource carries a strong `ETag` of the form `"sha256:<hex>"` and `Cache-Control: no-cache`. The `etag` fields
of the bodies hold the tag without the quotes HTTP requires in the header (`sha256:<hex>`); a consumer sends it quoted
in `If-None-Match`. A request whose `If-None-Match` matches the current `ETag` is answered `304 Not Modified` with an
empty body. There is no `since` parameter: a consumer keeps the tags of the indexes' entries and reads the resources
whose tag changed.

The tag is the SHA-256 of the body, except for a deployment, whose tag is that of its payload without the `etag`
field, and a day, whose tag is that of the tags of its deployments, one per line in the order of the day.

### Stored day tags

Reading every deployment of every day to compute the day index would not scale, so the tags of the deployments and
days are stored (tables `docs_deployment_digest`, `docs_deployment_day`). Every write that changes a deployment's
payload queues the deployment in `docs_digest_pending`, in its own transaction: recording a deployment or
undeployment, its final state and staging classification, a new artifact version or reference (which add build job
links), renaming or merging a system (which queues the system; the processor queues its deployments), and the data
retention deleting deployments (which queues their days). This queueing is part of the write: if it fails, the write
fails.

Right after the commit, the queue is processed on a thread of its own, outside the write: computing the tags neither
slows down nor fails the write. A failing batch is processed entry by entry, so that one failing entry does not hold
up the others; a failing entry stays queued and is retried after
`jeap.deploymentlog.docs-api.digest-retry-backoff` (default `PT15S`), doubling with each failure (counted in
`deploymentlog.docs-api.digests.error`), so that a passing failure does not use up its attempts within a burst of
writes; after 5 failed runs, some four minutes with the default, it is set aside (logged, counted in `deploymentlog.docs-api.digests.set-aside`) until the next
start, the next retry of the set aside entries (every `jeap.deploymentlog.docs-api.digest-set-aside-retry-interval`,
default `PT1H`, so that a failure that lasted longer than the attempts also heals) or `POST /api/jobs/docs-api/digests`. One run at a time processes the queue, across instances (ShedLock lock
`docsApiDigests`), so the stored tags have a single writer, and each instance has at most one thread waiting for
the lock; a run also starts every `jeap.deploymentlog.docs-api.digest-processing-interval` (default `PT15S`) as a
safety net. The day index therefore follows a write within moments, while `deployments/{externalId}` and
`deployment-days/{day}`, with their tags, are always read live.

After the start, each instance queues the deployments not queued yet that have no stored tag, or one computed before
the deployment's last modification (`deployment.last_modified`: its creation or final state), e.g. by an instance of a
version without the docs API, and the stored days whose number of deployments is not that of their stored tags (their
deployments were deleted unnoticed). It queues every deployment and every stored day when the stored tags were
computed for an older payload version (a release changing the payload), another shape of the payload (its records, or
how the Jackson release serializes fixed sample payloads; the docs API serializes with Jackson's defaults, independent
of `spring.jackson.*`) or another configuration of the links they embed (`jeap.deploymentlog.jira.url`,
`jeap.deploymentlog.documentation-generator.config.remedy-change-link-root-url`). Until the queue is processed, the
days recorded before are missing from the index or carry an outdated tag. Switch the scan for deployments and days
without a current tag off with `jeap.deploymentlog.docs-api.recompute-digests-on-startup: false`; a change of the
payload version or configuration still queues everything, so that the instances of only one payload version process
the queue.

The payload version is stored with the tags (table `docs_digest_state`). An instance of an older payload version, as
during a rolling upgrade or after a rollback, neither replaces the stored state at its start nor processes the queue:
it leaves both to the instances of the newer version, so that no tag of the older payload is stored. The same holds
for an instance whose link configuration differs from the one the last instance queueing everything had. After a
rollback, once every instance runs the older version, call `POST /api/jobs/docs-api/digests`: unlike the start, it
makes the calling instance's payload version and configuration the stored one, even if that is older, and queues every
deployment.

**Rolling upgrade to 18.0.0:** instances still running an older version record deployments and final states without
queueing them; the next start of an 18.x instance queues them (see above). An artifact version or reference they
record does not change `last_modified`: its build job links reach the stored tag only with the next change of the
deployment, or with `POST /api/jobs/docs-api/digests` (see [REST API](rest-api.md#jobs)) once every instance runs
18.x. Until an 18.x instance restarts after the rollout, the day index may lag behind what the older instances
recorded meanwhile; `deployments/{externalId}` and `deployment-days/{day}` are read live and never lag.

**Migration V40:** the first 18.x instance creates three indexes (`component_version(coordinates)`,
`deployment_references(reference_identifier)`, `reference(reference_identifier)`) in its Flyway migration, without
`CONCURRENTLY`. On PostgreSQL, writes to these tables wait while they are built: deployments, artifact versions and
references recorded meanwhile by the older instances are delayed (and may time out on a large deployment history).
Roll out at a quiet time, or create the indexes beforehand without blocking the writes; V40 skips existing ones:

```sql
CREATE INDEX CONCURRENTLY IF NOT EXISTS component_version_coordinates_idx ON component_version (coordinates);
CREATE INDEX CONCURRENTLY IF NOT EXISTS deployment_references_reference_identifier_idx
    ON deployment_references (reference_identifier);
CREATE INDEX CONCURRENTLY IF NOT EXISTS reference_reference_identifier_idx ON reference (reference_identifier);
```

A concurrent build that fails leaves an invalid index of that name, which V40 would skip: drop it and build it again
before the rollout (`select indexrelid::regclass from pg_index where not indisvalid`).

### Stored indexes

The systems and Jira projects indexes compute every resource they list: the systems index reads the current state and
the complete version flows of every component, the Jira projects index every deployment that names a Jira issue. Their
cost grows with the data, not with the changes, so no request computes them:

- One instance at a time (ShedLock lock `docsApiIndexes`) computes both every
  `jeap.deploymentlog.docs-api.index-refresh-interval` (default `PT5M`, first `PT10S` after the start), on a thread of
  its own, on the read replica with a timeout of `index-refresh-timeout-seconds` (default `600`), and stores them
  (table `docs_index_snapshot`). The lock is held for half the interval at least, so the instances compute them at
  most twice per interval together.
- Every request reads the stored index: a single row, also for a `304`. An index therefore lags behind the resources it
  lists by up to the interval plus the time to compute it.
- A request computes the index itself, as before, if the stored one is missing (before the first refresh after an
  upgrade), older than `index-max-age` (default `PT20M`: the refresh fails or stopped, logged) or was stored by an
  instance with another payload, index shape, link or staging configuration (a rolling upgrade). Such computed indexes
  are kept per instance for `index-cache-ttl` (default `PT1M`).

Watch the duration of the refresh (`deploymentlog.docs-api.index-refresh`, tagged with the index) and its failures
(`deploymentlog.docs-api.index-refresh.error`). A refresh recomputes both indexes whether or not anything changed:
it reads every system's current state and version flows and every deployment naming a Jira issue, so its cost grows
with the data. A shorter interval lets the indexes follow a write sooner at that cost, every interval, around the
clock. The schedule only hands a refresh to its own thread, so one starts every interval; a refresh still running at the
next tick skips it, and the next one starts at the first tick after it ended.
Its memory, on the other hand, does not grow with the data: it computes one system and one Jira project at a time and
clears the JPA persistence context after each, so it holds the entities of the largest one only, not every deployment.
If the refresh approaches the interval, raise the interval; if it
approaches its timeout, raise `index-refresh-timeout-seconds`.

When an instance shuts down, a running refresh stops before its next system or Jira project, logged at `INFO`: its
transaction rolls back and it releases the lock while the data source is still open, and the stored indexes stay as
they are. Another instance, or the new one, refreshes them at its next interval. Switch the refresh off with
`jeap.deploymentlog.docs-api.index-refresh-enabled: false`; requests then compute the indexes again.

## Webhook

The docs API is pulled by the Doc Service. With `jeap.deploymentlog.doc-service.webhook.enabled` (see
[Configuration](configuration.md#documentation-targets-confluence-and-the-doc-service)), the service also tells the
Doc Service what changed, so that it does not have to wait for its next import: it `POST`s a JSON body to the
configured webhook URL, with a client-credentials token of the configured client registration.

```json
{
  "eventId": "6f1c7c2e-6d1d-4c4e-9a59-3c1f0c2b8e47",
  "type": "deployment-finished",
  "occurredAt": "2026-12-11T10:15:30.123+01:00",
  "deployment": {
    "externalId": "my-component-dev-192",
    "etag": "sha256:9b1f…",
    "day": "2026-12-11"
  },
  "system": "my-system",
  "component": "my-component",
  "environment": "DEV",
  "jiraIssueKeys": ["JEAP-1"],
  "currentStateChanged": true
}
```

| Field                 | Meaning |
|-----------------------|---------|
| `eventId`             | Unique per call, so that a repeated delivery can be ignored. |
| `type`                | `deployment-started`, `undeployment-started` or `deployment-finished` (the final state of either). |
| `occurredAt`          | When the service recorded the event. |
| `deployment.externalId` | The deployment to read, `deployments/{externalId}`. |
| `deployment.etag`     | The entity tag of `deployments/{externalId}` after the event, without the quotes of the `ETag` header. |
| `deployment.day`      | Its deployment day, `deployment-days/{day}` (Europe/Zurich). |
| `system`, `component`, `environment` | The deployment's names, so that the current state and version flows of the system can be refreshed. |
| `jiraIssueKeys`       | The normalized Jira issue keys of its changelog, for the Jira issue pages. |
| `currentStateChanged` | Whether what is deployed changed: `true` for an undeployment and a successful deployment. |

The call is made after the recording has committed and is not retried; a failure is logged as a warning and never
fails the recording. Each deployment gets at most one `deployment-finished`: a repeated final state calls no webhook.

## Transactions

Every read runs in a read-only transaction on the read replica (`@TransactionalReadReplica`) and is retried once after
a database failover (`@RetryOnDatabaseFailover`), both from `jeap-spring-boot-tx`. A read is aborted after
`jeap.deploymentlog.docs-api.read-timeout-seconds` (default `120`). Without a configured replica the
reads run on the writer.

## See also

- [REST API](rest-api.md)
- [Configuration](configuration.md)
