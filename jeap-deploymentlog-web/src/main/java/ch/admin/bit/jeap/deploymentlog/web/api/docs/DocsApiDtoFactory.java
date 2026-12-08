package ch.admin.bit.jeap.deploymentlog.web.api.docs;

import ch.admin.bit.jeap.deploymentlog.docgen.JiraIssueKey;
import ch.admin.bit.jeap.deploymentlog.docgen.view.BuildJobLinkResolver.BuildJobLinks;
import ch.admin.bit.jeap.deploymentlog.docgen.view.BuildJobLinkResolver;
import ch.admin.bit.jeap.deploymentlog.docgen.view.ChangelogIssueKeys;
import ch.admin.bit.jeap.deploymentlog.docgen.view.DriftCalculator;
import ch.admin.bit.jeap.deploymentlog.docgen.view.DriftMarking;
import ch.admin.bit.jeap.deploymentlog.docgen.view.ExternalLinks;
import ch.admin.bit.jeap.deploymentlog.docgen.view.JiraIssueDeploymentStatus;
import ch.admin.bit.jeap.deploymentlog.docgen.view.VersionLatency;
import ch.admin.bit.jeap.deploymentlog.domain.Changelog;
import ch.admin.bit.jeap.deploymentlog.domain.Component;
import ch.admin.bit.jeap.deploymentlog.domain.ComponentVersion;
import ch.admin.bit.jeap.deploymentlog.domain.Deployment;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentSequence;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentTarget;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentType;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentUnit;
import ch.admin.bit.jeap.deploymentlog.domain.Environment;
import ch.admin.bit.jeap.deploymentlog.domain.EnvironmentComponentVersionState;
import ch.admin.bit.jeap.deploymentlog.domain.EnvironmentComponentVersionStateRepository;
import ch.admin.bit.jeap.deploymentlog.domain.EnvironmentRepository;
import ch.admin.bit.jeap.deploymentlog.domain.Link;
import ch.admin.bit.jeap.deploymentlog.domain.StagingEnvironmentResolver;
import ch.admin.bit.jeap.deploymentlog.domain.StagingHistoryEntry;
import ch.admin.bit.jeap.deploymentlog.domain.System;
import ch.admin.bit.jeap.deploymentlog.domain.SystemAlias;
import ch.admin.bit.jeap.deploymentlog.domain.VersionDeploymentRepository;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.CurrentStateDto.ComponentStateDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.CurrentStateDto.EnvironmentStateDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.CurrentStateDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.DeploymentPayloadDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.JiraIssueRefDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.JiraProjectIssuesDto.JiraIssueDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.JiraProjectIssuesDto.LatestDeploymentDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.JiraProjectIssuesDto.StatusDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.JiraProjectIssuesDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.ResourceRefDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.SystemIndexDto.ComponentRefDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.SystemIndexDto.SystemIndexEntryDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.SystemIndexDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.VersionFlowsDto.ComponentFlowsDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.VersionFlowsDto.FlowDeploymentDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.VersionFlowsDto.VersionFlowDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.VersionFlowsDto;
import lombok.RequiredArgsConstructor;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Builds the payloads of the docs API from the domain model. Runs inside the reader's transaction and opens none of
 * its own; the domain logic it applies (drift, latency, issue keys, links) is the one the Confluence pages use.
 */
@org.springframework.stereotype.Component
@RequiredArgsConstructor
class DocsApiDtoFactory {

    // Design D4's payload shape: a build job link is a label/url pair like the other links, not a bare URL; every
    // build job link carries the same label, there being no other name for it in the domain model.
    private static final String BUILD_JOB_LINK_LABEL = "Build";

    private final EnvironmentRepository environmentRepository;
    private final EnvironmentComponentVersionStateRepository environmentComponentVersionStateRepository;
    private final VersionDeploymentRepository versionDeploymentRepository;
    private final StagingEnvironmentResolver stagingEnvironmentResolver;
    private final ExternalLinks externalLinks;
    private final BuildJobLinkResolver buildJobLinkResolver;
    private final DocsApiEtagSupport etagSupport;

    /**
     * The index builds both resources of every system with the same code as the resources themselves, so the tags it
     * lists are byte-identical to theirs.
     */
    SystemIndexDto systemIndex(List<System> systems) {
        return new SystemIndexDto(systems.stream()
                .sorted(Comparator.comparing(System::getName))
                .map(system -> new SystemIndexEntryDto(
                        system.getName(),
                        system.getSystemGroup() == null ? null : system.getSystemGroup().getName(),
                        system.getAliases().stream().map(SystemAlias::getName).sorted().toList(),
                        system.getComponents().stream()
                                .sorted(Comparator.comparing(Component::getName))
                                .map(component -> new ComponentRefDto(component.getName(), component.isActive()))
                                .toList(),
                        new ResourceRefDto(etagSupport.entityTagOf(currentState(system)),
                                DocsApiPaths.currentStatePath(system.getName())),
                        new ResourceRefDto(etagSupport.entityTagOf(versionFlows(system)),
                                DocsApiPaths.versionFlowsPath(system.getName()))))
                .toList());
    }

    CurrentStateDto currentState(System system) {
        List<Environment> environments = environmentRepository.findEnvironmentsForSystem(system);
        List<Component> systemComponents = environmentComponentVersionStateRepository.findComponentsBySystem(system);
        // One query for the states of all components, instead of one per component and environment
        Map<String, EnvironmentComponentVersionState> states = new HashMap<>();
        environmentComponentVersionStateRepository.findByComponentIn(new HashSet<>(systemComponents))
                .forEach(state -> states.put(stateKey(state.getEnvironment(), state.getComponent()), state));
        List<ComponentStateDto> components = systemComponents.stream()
                .sorted(Comparator.comparing(Component::getName))
                .map(component -> componentState(component, environments, states))
                .toList();
        return new CurrentStateDto(system.getName(), components);
    }

    private static String stateKey(Environment environment, Component component) {
        return environment.getId() + "/" + component.getId();
    }

    private ComponentStateDto componentState(Component component, List<Environment> environments,
                                             Map<String, EnvironmentComponentVersionState> allStates) {
        // A tombstoned state is no current deployment: the component no longer runs on that environment
        List<Optional<EnvironmentComponentVersionState>> states = environments.stream()
                .map(environment -> Optional.ofNullable(allStates.get(stateKey(environment, component)))
                        .filter(state -> !state.isUndeployed()))
                .toList();
        // As on the system page: an environment without a deployment is compared like a non-development one
        List<DriftMarking> markings = DriftCalculator.markings(states.stream()
                .map(state -> state
                        .map(s -> new DriftCalculator.Stage(s.getComponentVersion().getVersionNumber(),
                                s.getEnvironment().isDevelopment()))
                        .orElse(new DriftCalculator.Stage(null, false)))
                .toList());

        List<EnvironmentStateDto> deployed = new ArrayList<>();
        for (int index = 0; index < environments.size(); index++) {
            DriftMarking marking = markings.get(index);
            states.get(index).ifPresent(state -> deployed.add(new EnvironmentStateDto(
                    state.getEnvironment().getName(),
                    state.getComponentVersion().getVersionName(),
                    DocsApiTime.of(state.getDeployment().getStartedAt()),
                    state.getDeployment().getExternalId(),
                    marking)));
        }
        return new ComponentStateDto(component.getName(), component.isActive(), deployed);
    }

    VersionFlowsDto versionFlows(System system) {
        List<ComponentFlowsDto> components = system.getComponents().stream()
                .sorted(Comparator.comparing(Component::getName))
                .map(this::componentFlows)
                .toList();
        return new VersionFlowsDto(system.getName(), components);
    }

    private ComponentFlowsDto componentFlows(Component component) {
        List<List<Deployment>> versions = versionDeploymentRepository.findAllVersions(component.getId());
        if (versions.isEmpty()) {
            return new ComponentFlowsDto(component.getName(), List.of());
        }
        List<StagingHistoryEntry> history = versionDeploymentRepository.history(component.getId());
        String startStage = stagingEnvironmentResolver.resolveStartEnvironment().getName();
        String endStage = stagingEnvironmentResolver.resolveDefaultFinalDeploymentEnvironment().getName();
        return new ComponentFlowsDto(component.getName(), versions.stream()
                .map(deployments -> versionFlow(deployments, history, startStage, endStage))
                .toList());
    }

    private VersionFlowDto versionFlow(List<Deployment> deployments, List<StagingHistoryEntry> history,
                                       String startStage, String endStage) {
        String version = deployments.getFirst().getComponentVersion().getVersionName();
        Duration latency = VersionLatency.of(history, version, startStage, endStage);
        List<Deployment> latestFirst = deployments.stream()
                .sorted(Comparator.comparing(Deployment::getStartedAt, Comparator.reverseOrder())
                        .thenComparing(Deployment::getExternalId))
                .toList();
        return new VersionFlowDto(
                version,
                DocsApiTime.of(latestFirst.getFirst().getStartedAt()),
                latency == null ? null : latency.toString(),
                jiraIssues(deployments),
                latestFirst.stream().map(DocsApiDtoFactory::flowDeployment).toList());
    }

    private static FlowDeploymentDto flowDeployment(Deployment deployment) {
        return new FlowDeploymentDto(
                deployment.getExternalId(),
                deployment.getEnvironment().getName(),
                DocsApiTime.of(deployment.getStartedAt()),
                deployment.getState(),
                deployment.getStagingType(),
                deployment.getFinalDeploymentEnvironments().stream().sorted().toList());
    }

    List<JiraIssueRefDto> jiraIssues(List<Deployment> deployments) {
        return ChangelogIssueKeys.of(deployments).stream()
                .map(key -> new JiraIssueRefDto(key, externalLinks.jiraIssueUrl(key)))
                .toList();
    }

    /**
     * The payload of a deployment without its entity tag; {@link DeploymentDigests} computes and adds it.
     */
    DeploymentPayloadDto deployment(Deployment deployment) {
        return deployment(deployment, buildJobLinkResolver.forDeployments(List.of(deployment)));
    }

    /**
     * Maps several deployments, loading their build job links at once.
     *
     * @return the payloads, in the order of {@code deployments}
     */
    List<DeploymentPayloadDto> deployments(List<Deployment> deployments) {
        BuildJobLinks buildJobLinks = buildJobLinkResolver.forDeployments(deployments);
        return deployments.stream().map(deployment -> deployment(deployment, buildJobLinks)).toList();
    }

    /**
     * @param buildJobLinks the build job links loaded for a set of deployments including this one
     */
    DeploymentPayloadDto deployment(Deployment deployment, BuildJobLinks buildJobLinks) {
        ComponentVersion componentVersion = deployment.getComponentVersion();
        DeploymentUnit unit = componentVersion.getDeploymentUnit();
        DeploymentTarget target = deployment.getTarget();
        Changelog changelog = deployment.getChangelog();
        return new DeploymentPayloadDto(
                deployment.getExternalId(),
                deployment.getSequence() == DeploymentSequence.UNDEPLOYED
                        ? DeploymentPayloadDto.Kind.UNDEPLOYMENT : DeploymentPayloadDto.Kind.DEPLOYMENT,
                deployment.getState(),
                deployment.getStateMessage(),
                DocsApiTime.of(deployment.getStartedAt()),
                DocsApiTime.of(deployment.getEndedAt()),
                deployment.getStartedBy(),
                componentVersion.getComponent().getSystem().getName(),
                componentVersion.getComponent().getName(),
                deployment.getEnvironment().getName(),
                deployment.getSequence(),
                sorted(deployment.getDeploymentTypes()),
                deployment.getStagingType(),
                sorted(deployment.getFinalDeploymentEnvironments()),
                new DeploymentPayloadDto.VersionDto(componentVersion.getVersionName(),
                        DocsApiTime.of(componentVersion.getCommittedAt()), componentVersion.getVersionControlUrl(),
                        new DeploymentPayloadDto.DeploymentUnitDto(unit.getType(), unit.getCoordinates(),
                                unit.getArtifactRepositoryUrl())),
                target == null ? null
                        : new DeploymentPayloadDto.TargetDto(target.getType(), target.getUrl(), target.getDetails()),
                deployment.getRemedyChangeId() == null ? null
                        : new DeploymentPayloadDto.RemedyChangeDto(deployment.getRemedyChangeId(),
                        externalLinks.remedyChangeUrl(deployment.getRemedyChangeId())),
                nullToEmpty(deployment.getLinks()).stream()
                        .sorted(Comparator.comparing(Link::getLabel, Comparator.nullsFirst(Comparator.<String>naturalOrder()))
                                .thenComparing(Link::getUrl, Comparator.nullsFirst(Comparator.<String>naturalOrder())))
                        .map(link -> new DeploymentPayloadDto.LinkDto(link.getLabel(), link.getUrl()))
                        .toList(),
                deployment.getProperties() == null ? new TreeMap<>() : new TreeMap<>(deployment.getProperties()),
                sorted(deployment.getReferenceIdentifiers()),
                buildJobLinks.of(unit, deployment.getReferenceIdentifiers()).stream()
                        .sorted()
                        .map(url -> new DeploymentPayloadDto.LinkDto(BUILD_JOB_LINK_LABEL, url))
                        .toList(),
                changelog == null ? null : new DeploymentPayloadDto.ChangelogDto(changelog.getComment(),
                        changelog.getComparedToVersion(), jiraIssues(List.of(deployment))),
                null);
    }

    /**
     * The issues resources of the Jira projects the changelogs of {@code deployments} name issues of.
     *
     * @param deployments every deployment naming an issue of the projects, regardless of when it started
     * @param project     whether to deliver a project
     * @return the projects by key
     */
    SortedMap<String, JiraProjectIssuesDto> jiraProjects(List<Deployment> deployments, Predicate<String> project) {
        Map<String, List<Deployment>> deploymentsByIssue = new HashMap<>();
        Map<String, JiraIssueKey.Parsed> issues = new HashMap<>();
        for (Deployment deployment : deployments) {
            for (JiraIssueKey.Parsed issue : parsedIssueKeys(deployment)) {
                if (project.test(issue.projectKey())) {
                    issues.putIfAbsent(issue.issueKey(), issue);
                    deploymentsByIssue.computeIfAbsent(issue.issueKey(), key -> new ArrayList<>()).add(deployment);
                }
            }
        }
        SortedMap<String, JiraProjectIssuesDto> projects = new TreeMap<>();
        issues.values().stream()
                .collect(Collectors.groupingBy(JiraIssueKey.Parsed::projectKey))
                .forEach((projectKey, projectIssues) -> projects.put(projectKey, new JiraProjectIssuesDto(projectKey,
                        projectIssues.stream()
                                .sorted(BY_ISSUE_NUMBER)
                                .map(issue -> jiraIssue(issue.issueKey(), deploymentsByIssue.get(issue.issueKey())))
                                .toList())));
        return projects;
    }

    // An undeployment carries no links, and older rows may lack other collections as well
    private static <T> Collection<T> nullToEmpty(Collection<T> values) {
        return values == null ? List.of() : values;
    }

    private static <T extends Comparable<? super T>> List<T> sorted(Collection<T> values) {
        return nullToEmpty(values).stream().sorted().toList();
    }

    private JiraIssueDto jiraIssue(String issueKey, List<Deployment> deployments) {
        List<Deployment> chronological = deployments.stream()
                .sorted(Comparator.comparing(Deployment::getStartedAt).thenComparing(Deployment::getExternalId))
                .toList();
        JiraIssueDeploymentStatus status = JiraIssueDeploymentStatus.of(chronological.stream()
                .filter(deployment -> deployment.getDeploymentTypes().contains(DeploymentType.CODE))
                .toList());
        Deployment latest = chronological.getLast();
        return new JiraIssueDto(issueKey, externalLinks.jiraIssueUrl(issueKey),
                new StatusDto(status.reached(), status.failedHigher()),
                new LatestDeploymentDto(latest.getExternalId(), DocsApiTime.of(latest.getStartedAt())),
                chronological.stream().map(Deployment::getExternalId).toList());
    }

    private static Set<JiraIssueKey.Parsed> parsedIssueKeys(Deployment deployment) {
        Changelog changelog = deployment.getChangelog();
        if (changelog == null || changelog.getJiraIssueKeys() == null) {
            return Set.of();
        }
        return changelog.getJiraIssueKeys().stream()
                .map(JiraIssueKey::parse)
                .flatMap(Optional::stream)
                .collect(Collectors.toSet());
    }

    // By number without parsing it: the key pattern allows numbers beyond a long. Numbers have no leading zero, so
    // a shorter number is a smaller one
    private static final Comparator<JiraIssueKey.Parsed> BY_ISSUE_NUMBER = Comparator
            .comparingInt((JiraIssueKey.Parsed issue) -> issueNumber(issue).length())
            .thenComparing(DocsApiDtoFactory::issueNumber);

    private static String issueNumber(JiraIssueKey.Parsed issue) {
        return issue.issueKey().substring(issue.projectKey().length() + 1);
    }
}
