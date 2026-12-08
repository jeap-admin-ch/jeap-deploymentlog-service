package ch.admin.bit.jeap.deploymentlog.docgen;

import ch.admin.bit.jeap.deploymentlog.docgen.model.JiraProjectIssueDto;
import ch.admin.bit.jeap.deploymentlog.docgen.model.JiraProjectPageDto;
import ch.admin.bit.jeap.deploymentlog.domain.Changelog;
import ch.admin.bit.jeap.deploymentlog.domain.Deployment;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentRepository;
import ch.admin.bit.jeap.deploymentlog.domain.JiraIssuePageRepository;
import ch.admin.bit.jeap.deploymentlog.jira.JiraWebClientProperties;
import ch.admin.bit.jeap.deploymentlog.docgen.view.ExternalLinks;
import ch.admin.bit.jeap.deploymentlog.docgen.view.JiraIssueDeploymentStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.stereotype.Component;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

@Component
@RequiredArgsConstructor
// Read from the writer: page generation must see the deployment and page tracking just committed.
@Transactional
class JiraProjectPageDtoFactory {

    private static final DateTimeFormatter DATE_TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final DeploymentRepository deploymentRepository;
    private final DocumentationGeneratorConfluenceProperties confluenceProperties;
    private final JiraWebClientProperties jiraProperties;
    private final JiraIssuePageRepository jiraIssuePageRepository;

    /**
     * Projects with at least one issue referenced by a deployment started within the change view activity period.
     */
    Set<String> activeProjectKeys(ZonedDateTime generatedAt) {
        ZonedDateTime activeSince = generatedAt.minus(confluenceProperties.getChangeViewActivityPeriod());
        return deploymentRepository.findDeploymentsWithJiraIssuesStartedAtOrAfter(activeSince).stream()
                .flatMap(deployment -> issueKeys(deployment).stream())
                .map(JiraIssueKey::parse)
                .flatMap(Optional::stream)
                .map(JiraIssueKey.Parsed::projectKey)
                .collect(Collectors.toCollection(TreeSet::new));
    }

    /**
     * The project page of an active project, reading only the deployments referencing that project's issues.
     */
    Optional<JiraProjectPageDto> createActiveProject(String projectKey, ZonedDateTime generatedAt) {
        ZonedDateTime activeSince = generatedAt.minus(confluenceProperties.getChangeViewActivityPeriod());
        List<Deployment> recentDeployments = deploymentRepository
                .findDeploymentsWithJiraIssuesOfProjectStartedAtOrAfter(projectKey, activeSince);
        return createProjects(recentDeployments, issue -> issue.projectKey().equals(projectKey)).stream()
                .findFirst();
    }

    private List<JiraProjectPageDto> createProjects(List<Deployment> recentDeployments,
                                                    Predicate<JiraIssueKey.Parsed> includedIssues) {
        Map<String, JiraIssueKey.Parsed> activeIssues = recentDeployments.stream()
                .flatMap(deployment -> issueKeys(deployment).stream())
                .map(JiraIssueKey::parse)
                .flatMap(Optional::stream)
                .filter(includedIssues)
                .collect(Collectors.toMap(JiraIssueKey.Parsed::issueKey, Function.identity(), (left, right) -> left,
                        TreeMap::new));
        if (activeIssues.isEmpty()) {
            return List.of();
        }

        Map<String, ZonedDateTime> latestDeployments = latestDeploymentByIssue(recentDeployments);
        Map<String, List<Deployment>> codeDeployments = deploymentsByIssue(
                deploymentRepository.findCodeDeploymentsForJiraIssues(activeIssues.keySet()));

        return activeIssues.values().stream()
                .collect(Collectors.groupingBy(JiraIssueKey.Parsed::projectKey, TreeMap::new, Collectors.toList()))
                .entrySet().stream()
                .map(entry -> JiraProjectPageDto.builder()
                        .projectKey(entry.getKey())
                        .confluenceSpaceKey(confluenceProperties.getSpaceKey())
                        .activityPeriod(confluenceProperties.getChangeViewActivityPeriod())
                        .issues(entry.getValue().stream()
                                .map(issue -> toIssueDto(issue.issueKey(), latestDeployments.get(issue.issueKey()),
                                        codeDeployments.getOrDefault(issue.issueKey(), List.of())))
                                .sorted(issueComparator())
                                .toList())
                        .build())
                .toList();
    }

    static Set<JiraIssueKey.Parsed> parsedIssueKeys(Deployment deployment) {
        return issueKeys(deployment).stream()
                .map(JiraIssueKey::parse)
                .flatMap(Optional::stream)
                .collect(Collectors.toCollection(() -> new TreeSet<>(
                        Comparator.comparing(JiraIssueKey.Parsed::issueKey))));
    }

    private JiraProjectIssueDto toIssueDto(String issueKey, ZonedDateTime latestDeployment,
                                           List<Deployment> codeDeployments) {
        JiraIssueDeploymentStatus status = JiraIssueDeploymentStatus.of(codeDeployments);

        return JiraProjectIssueDto.builder()
                .issueKey(issueKey)
                .jiraIssueUrl(jiraIssueUrl(issueKey))
                .deploymentLogIssuePageUrl(jiraIssuePageRepository.findByIssueKey(issueKey)
                        .map(page -> confluencePageUrl(page.getPageId()))
                        .orElse(null))
                .latestDeploymentAt(format(latestDeployment))
                .highestSuccessfulStage(status.reached() == null ? "N/A" : status.reached())
                .failedHigherStage(status.failedHigher())
                .successfullyDeployedToProduction(status.deployedToProduction())
                .build();
    }

    private Map<String, ZonedDateTime> latestDeploymentByIssue(List<Deployment> deployments) {
        Map<String, ZonedDateTime> result = new HashMap<>();
        deployments.forEach(deployment -> normalizedIssueKeys(deployment).forEach(issueKey ->
                result.merge(issueKey, deployment.getStartedAt(), (left, right) -> left.isAfter(right) ? left : right)));
        return result;
    }

    private Map<String, List<Deployment>> deploymentsByIssue(List<Deployment> deployments) {
        Map<String, List<Deployment>> result = new HashMap<>();
        deployments.forEach(deployment -> normalizedIssueKeys(deployment).forEach(issueKey ->
                result.computeIfAbsent(issueKey, ignored -> new ArrayList<>()).add(deployment)));
        return result;
    }

    static Set<String> normalizedIssueKeys(Deployment deployment) {
        return issueKeys(deployment).stream()
                .map(JiraIssueKey::parse)
                .flatMap(Optional::stream)
                .map(JiraIssueKey.Parsed::issueKey)
                .collect(Collectors.toSet());
    }

    private static Set<String> issueKeys(Deployment deployment) {
        Changelog changelog = deployment.getChangelog();
        return changelog == null || changelog.getJiraIssueKeys() == null
                ? Set.of()
                : changelog.getJiraIssueKeys();
    }

    private Comparator<JiraProjectIssueDto> issueComparator() {
        return Comparator.comparing(JiraProjectIssueDto::isSuccessfullyDeployedToProduction)
                .thenComparing(JiraProjectIssueDto::getLatestDeploymentAt, Comparator.reverseOrder())
                .thenComparing(JiraProjectIssueDto::getIssueKey);
    }

    private String jiraIssueUrl(String issueKey) {
        return ExternalLinks.jiraIssueUrl(jiraProperties.getUrl(), issueKey);
    }

    private String confluencePageUrl(String pageId) {
        String confluenceUrl = confluenceProperties.getUrl();
        if (pageId == null || pageId.isBlank() || confluenceUrl == null || confluenceUrl.isBlank()) {
            return null;
        }
        return (confluenceUrl.endsWith("/") ? confluenceUrl : confluenceUrl + "/")
                + "pages/viewpage.action?pageId=" + pageId;
    }

    private String format(ZonedDateTime timestamp) {
        return timestamp.withZoneSameInstant(ZoneId.systemDefault()).format(DATE_TIME_FORMATTER);
    }
}
