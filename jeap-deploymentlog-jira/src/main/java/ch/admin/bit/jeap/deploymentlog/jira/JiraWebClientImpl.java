package ch.admin.bit.jeap.deploymentlog.jira;

import ch.admin.bit.jeap.deploymentlog.jira.dto.JiraIssueDto;
import ch.admin.bit.jeap.deploymentlog.jira.dto.JiraProjectDto;
import ch.admin.bit.jeap.deploymentlog.jira.dto.JiraSearchResultDto;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Slf4j
public class JiraWebClientImpl implements JiraWebClient {

    static final String DOC_SERVICE_APPLICATION_NAME = "jEAP Doc Service";

    /**
     * Syntactically valid jira issue keys: project key (starting with a letter, at least two characters),
     * a dash and the issue number. Anything else is never sent to jira and directly reported as not found.
     */
    private static final Pattern ISSUE_KEY_PATTERN = Pattern.compile("[A-Z][A-Z0-9_]+-\\d+");
    private static final int SEARCH_CHUNK_SIZE = 50;
    private static final Duration VISIBLE_PROJECTS_CACHE_TTL = Duration.ofMinutes(5);

    private static final ObjectMapper objectMapper = new JsonMapper();
    private final RestClient restClient;
    private final String documentationRootUrl;
    private final String appId;
    private final Set<String> labelCheckExemptIssueTypes;
    private final AtomicReference<CachedProjects> visibleProjectsCache = new AtomicReference<>();

    private record CachedProjects(Set<String> projectKeys, Instant fetchedAt) {
    }

    public JiraWebClientImpl(JiraWebClientProperties props, String documentationRootUrl, RestClient.Builder restClientBuilder) {
        this.documentationRootUrl = documentationRootUrl;
        this.appId = props.getAppId();
        this.labelCheckExemptIssueTypes = props.getLabelCheckExemptIssueTypes().stream()
                .map(issueType -> issueType.toUpperCase(Locale.ROOT))
                .collect(Collectors.toUnmodifiableSet());
        this.restClient = restClientBuilder
                .defaultHeaders(header -> header.setBasicAuth(props.getUsername(), props.getPassword()))
                .baseUrl(
                        UriComponentsBuilder
                                .fromUriString(props.getUrl())
                                .pathSegment("rest", "api", "2")
                                .build()
                                .toString())
                .build();
    }

    @Override
    public void updateIssueWithConfluenceLink(String jiraIssueKey, String pageId) {
        final String url = "/issue/" + jiraIssueKey + "/remotelink";
        log.debug("Call jira api with url '{}' and pageId '{}'", url, pageId);

        final String confluenceLink = documentationRootUrl + pageId;

        final String updateIssueBodyValue = """
                {\
                    "application": {\
                        "type": "com.atlassian.confluence",\
                        "name": "Confluence"\
                    },\
                    "relationship": "mentioned in",\
                    "globalId": "appId=%3$s&pageId=%1$s",\
                    "object": {\
                        "url": "%2$s",\
                        "title": "Page"\
                    }\
                }\
                """;

        restClient.post()
                .uri(url)
                .contentType(MediaType.APPLICATION_JSON)
                .body(updateIssueBodyValue.formatted(pageId, confluenceLink, appId))
                .retrieve()
                .toBodilessEntity();
        log.info("Jira issue '{}' updated with confluence link '{}'", jiraIssueKey, confluenceLink);

    }

    @Override
    public void upsertDeploymentLogIssuePageRemoteLink(String jiraIssueKey, String pageId) {
        upsertDeploymentLogIssueRemoteLink(jiraIssueKey, documentationRootUrl + pageId,
                Map.of("type", "com.atlassian.confluence", "name", "Confluence"));
    }

    @Override
    public void upsertDeploymentLogIssueDocServiceRemoteLink(String jiraIssueKey, String url) {
        upsertDeploymentLogIssueRemoteLink(jiraIssueKey, url, Map.of("name", DOC_SERVICE_APPLICATION_NAME));
    }

    private void upsertDeploymentLogIssueRemoteLink(String jiraIssueKey, String linkUrl, Map<String, String> application) {
        final String normalizedIssueKey = jiraIssueKey.trim().toUpperCase(Locale.ROOT);
        final String url = "/issue/" + normalizedIssueKey + "/remotelink";
        // The global ID identifies the link: writing it again overwrites the issue's link, whatever it points to
        final Map<String, Object> body = Map.of(
                "application", application,
                "relationship", "mentioned in",
                "globalId", "appId=%s&deploymentLogIssue=%s".formatted(appId, normalizedIssueKey),
                "object", Map.of(
                        "url", linkUrl,
                        "title", "DeploymentLog Issue " + normalizedIssueKey));

        try {
            restClient.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(objectMapper.writeValueAsString(body))
                    .retrieve()
                    .toBodilessEntity();
        } catch (HttpClientErrorException.NotFound ex) {
            throw new JiraIssueNotFoundException(normalizedIssueKey, ex);
        }
        log.info("Jira issue '{}' updated with stable DeploymentLog issue link '{}'", normalizedIssueKey, linkUrl);
    }

    @Override
    public JiraIssuesSearchResult searchIssuesLabels(Set<String> jiraIssueKeys) {
        SortedSet<String> notFoundIssueKeys = new TreeSet<>();
        List<String> validIssueKeys = new ArrayList<>();
        jiraIssueKeys.stream()
                .filter(Objects::nonNull)
                .map(key -> key.trim().toUpperCase(Locale.ROOT))
                .filter(key -> !key.isEmpty())
                .distinct()
                .forEach(key -> {
                    if (ISSUE_KEY_PATTERN.matcher(key).matches()) {
                        validIssueKeys.add(key);
                    } else {
                        log.debug("Not looking up syntactically invalid jira issue key '{}'", key);
                        notFoundIssueKeys.add(key);
                    }
                });

        Map<String, List<String>> labelsByIssueKey = new TreeMap<>();
        SortedSet<String> ignoredIssueKeys = new TreeSet<>();
        for (int fromIndex = 0; fromIndex < validIssueKeys.size(); fromIndex += SEARCH_CHUNK_SIZE) {
            List<String> chunk = validIssueKeys.subList(fromIndex, Math.min(fromIndex + SEARCH_CHUNK_SIZE, validIssueKeys.size()));
            searchIssuesChunk(chunk).forEach(issue -> {
                if (isLabelCheckExempt(issue)) {
                    ignoredIssueKeys.add(normalizedKey(issue));
                } else {
                    labelsByIssueKey.put(normalizedKey(issue), labels(issue));
                }
            });
        }
        validIssueKeys.stream()
                .filter(key -> !labelsByIssueKey.containsKey(key) && !ignoredIssueKeys.contains(key))
                .forEach(notFoundIssueKeys::add);

        log.debug("Received jira issues with labels '{}', issues with ignored labels '{}', issue keys not resolved in jira: '{}'",
                labelsByIssueKey, ignoredIssueKeys, notFoundIssueKeys);
        return JiraIssuesSearchResult.builder()
                .labelsByIssueKey(labelsByIssueKey)
                .ignoredIssueKeys(List.copyOf(ignoredIssueKeys))
                .notFoundIssueKeys(notFoundIssueKeys)
                .build();
    }

    // Returns the resolved issues (including their type and labels), not just labels, so that callers can
    // tell label-check-exempt issue types (e.g. Epic) apart from other issue types.
    private List<JiraIssueDto> searchIssuesChunk(List<String> issueKeys) {
        // Issue keys are quoted to avoid JQL parsing errors for keys resembling JQL reserved words (e.g. AND-1).
        // The keys are validated against ISSUE_KEY_PATTERN and can therefore not break out of the quotes.
        final String jql = issueKeys.stream()
                .map(key -> "\"" + key + "\"")
                .collect(Collectors.joining(",", "key in (", ")"));
        // validateQuery=false makes jira silently ignore issue keys that do not exist or are not readable
        // for the deployment log jira user, instead of rejecting the whole query with a 400 response.
        final Map<String, Object> searchRequest = Map.of(
                "jql", jql,
                "fields", List.of("key", "labels", "issuetype"),
                "validateQuery", false,
                "maxResults", issueKeys.size());

        log.debug("Call jira api with url '/search' and jql '{}'", jql);
        final String action = "searching the labels of the jira issues " + issueKeys;
        try {
            final JiraSearchResultDto searchResult = restClient
                    .post()
                    .uri("/search")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(objectMapper.writeValueAsString(searchRequest))
                    .retrieve()
                    .body(JiraSearchResultDto.class);
            if (searchResult == null || searchResult.getIssues() == null) {
                // A 2xx response without a result body is a fundamental jira problem. It must be mapped
                // explicitly: an unclassified exception (e.g. a NullPointerException) would neither be
                // retried nor translated into a meaningful response by the exception handling.
                throw JiraUnavailableException.emptyJiraResponse(action);
            }
            return searchResult.getIssues().stream()
                    .filter(JiraWebClientImpl::hasKey)
                    .toList();
        } catch (HttpClientErrorException e) {
            throw JiraUnavailableException.jiraClientError(action, e);
        }
    }

    private static boolean hasKey(JiraIssueDto issue) {
        if (issue.getKey() == null) {
            log.warn("Ignoring malformed jira issue without key in the jira search response");
            return false;
        }
        return true;
    }

    private static String normalizedKey(JiraIssueDto issue) {
        return issue.getKey().toUpperCase(Locale.ROOT);
    }

    private boolean isLabelCheckExempt(JiraIssueDto issue) {
        return issue.getFields() != null
                && issue.getFields().getIssuetype() != null
                && issue.getFields().getIssuetype().getName() != null
                && labelCheckExemptIssueTypes.contains(issue.getFields().getIssuetype().getName().toUpperCase(Locale.ROOT));
    }

    private static List<String> labels(JiraIssueDto issue) {
        if (issue.getFields() == null || issue.getFields().getLabels() == null) {
            return List.of();
        }
        return issue.getFields().getLabels();
    }

    @Override
    public Set<String> getVisibleProjectKeys() {
        CachedProjects cached = visibleProjectsCache.get();
        if (cached != null && cached.fetchedAt().plus(VISIBLE_PROJECTS_CACHE_TTL).isAfter(Instant.now())) {
            return cached.projectKeys();
        }

        log.debug("Call jira api with url '/project'");
        final String action = "fetching the jira projects visible to the deployment log jira user";
        try {
            JiraProjectDto[] projects = restClient
                    .get()
                    .uri("/project")
                    .retrieve()
                    .body(JiraProjectDto[].class);
            if (projects == null) {
                throw JiraUnavailableException.emptyJiraResponse(action);
            }
            Set<String> projectKeys = Arrays.stream(projects)
                    .map(JiraProjectDto::getKey)
                    .filter(Objects::nonNull)
                    .map(key -> key.toUpperCase(Locale.ROOT))
                    .collect(Collectors.toUnmodifiableSet());
            log.debug("Fetched {} jira projects visible to the deployment log jira user", projectKeys.size());
            visibleProjectsCache.set(new CachedProjects(projectKeys, Instant.now()));
            return projectKeys;
        } catch (HttpClientErrorException e) {
            throw JiraUnavailableException.jiraClientError(action, e);
        }
    }
}
