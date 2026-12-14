# AGENTS.md: jeap-deploymentlog-docgen

Confluence documentation generation and the Jira links. What is generated, when, and how conflicts are handled is
in [Documentation generation](../docs/documentation-generation.md).

## Generation flow

1. `DeploymentController` (web) records a deployment through `DeploymentService`.
2. `DocgenAsyncService` (`@Async`) refreshes the pages of the deployment, the system, undeployments and the deployment
   lists. Errors increment `deploymentlog.docgen.deploymentpages.error`; they never fail the request.
3. `DocumentationGenerator` renders with Thymeleaf (`TemplateRenderer`), publishes through `ConfluenceAdapter` and
   links Jira issues through `JiraAdapter`.
4. `SchedulingService` repairs and cleans up: missing page generation, housekeeping and the lag metrics. The cron
   annotations default to `-`, but the web module's `deploymentlogDefaultProperties.properties` turns both jobs on
   ([Operations](../docs/operations.md#scheduled-jobs)).

`JobsController` (web, `/api/jobs/docgen...`) exposes manual regeneration triggers.

## Rules

- **Confluence switch:** a new Confluence trigger must check `confluenceDisabled()` (see the root AGENTS.md,
  "Documentation targets").
- **Confluence client:** `ConfluenceAdapterImpl` wraps `asciidoc-confluence-publisher-client` (version pinned by the
  `asciidoc-confluence-publisher-client.version` property in the root `pom.xml`). Use `ConfluenceRestV1Client`, not
  the V2 variant: error handling reads the HTTP status out of the exception message (`response: 404`,
  `response: 409`), which depends on the v1 `/rest/api/content` endpoints. `ConfluenceAdapter` retries
  `RequestFailedException` through a class-level `@Retryable`.
- **Doc Service links** (`links-target: doc-service`): `JiraIssuePageGenerator` writes no Confluence link.
  `JiraRemoteLinkWriter` writes the Doc Service issue link under the same `globalId` as the Confluence link and stores
  the last written URL (`jira_issue_remote_link`). `DocServiceLinks.slug` and `queryValue` must match the Doc
  Service's slug and query encoding exactly.
