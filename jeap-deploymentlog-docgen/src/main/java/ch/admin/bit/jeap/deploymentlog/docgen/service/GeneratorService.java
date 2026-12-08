package ch.admin.bit.jeap.deploymentlog.docgen.service;

import ch.admin.bit.jeap.deploymentlog.docgen.DocumentationGenerator;
import ch.admin.bit.jeap.deploymentlog.docgen.DocumentationGeneratorConfluenceProperties;
import ch.admin.bit.jeap.deploymentlog.docgen.DocumentationGeneratorProperties;
import ch.admin.bit.jeap.deploymentlog.docgen.model.*;
import ch.admin.bit.jeap.deploymentlog.docgen.view.BuildJobLinkResolver;
import ch.admin.bit.jeap.deploymentlog.docgen.view.DriftCalculator;
import ch.admin.bit.jeap.deploymentlog.docgen.view.DriftMarking;
import ch.admin.bit.jeap.deploymentlog.domain.System;
import ch.admin.bit.jeap.deploymentlog.domain.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
// Read from the writer: page generation must see the deployment and page tracking just committed.
@Transactional
public class GeneratorService {

    private static final DateTimeFormatter DATE_TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final ComponentPageRepository componentPageRepository;
    private final DocumentationGeneratorConfluenceProperties confluenceProperties;
    private final EnvironmentRepository environmentRepository;
    private final DeploymentRepository deploymentRepository;
    private final SystemPageRepository systemPageRepository;
    private final EnvironmentHistoryPageRepository environmentHistoryPageRepository;
    private final DeploymentListPageRepository deploymentListPageRepository;
    private final DeploymentPageRepository deploymentPageRepository;
    private final EnvironmentComponentVersionStateRepository environmentComponentVersionStateRepository;
    private final BuildJobLinkResolver buildJobLinkResolver;
    private final DocumentationGeneratorProperties documentationGeneratorProperties;

    public SystemPageDto createSystemPageDto(System system) {

        List<Environment> environmentList = environmentRepository.findEnvironmentsForSystem(system);

        List<String> environmentNamesList = environmentList.stream()
                .map(Environment::getName)
                .toList();

        List<Component> componentList =
                environmentComponentVersionStateRepository.findComponentsBySystem(system);
        Map<UUID, String> componentPageUrls = componentPageUrls(componentList.stream()
                .map(Component::getId)
                .collect(Collectors.toSet()));

        List<ComponentDto> componentDtos = componentList.stream()
                .map(component -> ComponentDto.builder()
                        .componentName(component.getName())
                        .componentPageUrl(componentPageUrls.get(component.getId()))
                        .componentEnvDtoList(createComponentEnvDtoList(component, environmentList))
                        .build())
                .sorted(Comparator.comparing(ComponentDto::getComponentName))
                .toList();

        return SystemPageDto.builder()
                .name(system.getName())
                .environmentNamesArrayList(environmentNamesList)
                .componentList(componentDtos)
                .build();
    }

    private List<ComponentEnvDto> createComponentEnvDtoList(Component component,
                                                            List<Environment> environmentList) {
        List<ComponentEnvDto> componentEnvDtoList = new ArrayList<>();

        environmentList.forEach(environment -> {
            // A tombstoned state is not a current deployment: the component no longer runs on this
            // environment, and the page must show it as absent rather than as still deployed "(undeployed)".
            Optional<EnvironmentComponentVersionState> envCompOpt = environmentComponentVersionStateRepository.findByEnvironmentAndComponent(environment, component)
                    .filter(state -> !state.isUndeployed());
            if (envCompOpt.isPresent()) {
                EnvironmentComponentVersionState envCompVersionState = envCompOpt.get();
                ComponentEnvDto componentEnvDto = ComponentEnvDto.builder()
                        .versionNumber(envCompVersionState.getComponentVersion().getVersionNumber())
                        .versionName(envCompVersionState.getComponentVersion().getVersionName())
                        .versionControlUrl(envCompVersionState.getComponentVersion().getVersionControlUrl())
                        .deployedAt(getStartedAtFormatted(envCompVersionState.getDeployment()))
                        .deploymentLetterUrl(createDeploymentLetterLink(envCompVersionState.getDeployment()))
                        .color(Color.NONE)
                        .developmentEnvironment(environment.isDevelopment())
                        .build();
                componentEnvDtoList.add(componentEnvDto);
            } else {
                ComponentEnvDto componentEnvDto = ComponentEnvDto.builder()
                        .color(Color.NONE)
                        .build();
                componentEnvDtoList.add(componentEnvDto);
            }
        });

        List<DriftMarking> markings = DriftCalculator.markings(componentEnvDtoList.stream()
                .map(dto -> new DriftCalculator.Stage(dto.getVersionNumber(), dto.isDevelopmentEnvironment()))
                .toList());
        for (int index = 0; index < componentEnvDtoList.size(); index++) {
            componentEnvDtoList.get(index).setColor(color(markings.get(index)));
        }
        return componentEnvDtoList;
    }

    private static Color color(DriftMarking marking) {
        return switch (marking) {
            case CONSISTENT -> Color.ALL_IDENTICAL;
            case LOWER_NEXT_STAGE -> Color.HIGHER_THAN_NEXT_STAGE;
            case MISSING_NEXT_STAGE -> Color.MISSES_NEXT_STAGE;
            case NONE -> Color.NONE;
        };
    }

    private String getStartedAtFormatted(Deployment deployment) {
        return deployment.getStartedAt()
                .withZoneSameInstant(ZoneId.systemDefault())
                .format(DATE_TIME_FORMATTER);
    }

    private String getEndedAtFormatted(Deployment deployment) {
        return deployment.getEndedAt() == null ? "" : deployment.getEndedAt()
                .withZoneSameInstant(ZoneId.systemDefault())
                .format(DATE_TIME_FORMATTER);
    }

    /**
     * Return a String that can be used as Link in the Template
     */
    private String createDeploymentLetterLink(Deployment deployment) {
        String componentName = deployment.getComponentVersion().getComponent().getName();
        String startedAtFormatted = getStartedAtFormatted(deployment);
        String deploymentLetterLink = startedAtFormatted + " " + componentName + " (" + deployment.getEnvironment().getName() + ")";
        if (DeploymentSequence.UNDEPLOYED.equals(deployment.getSequence())) {
            deploymentLetterLink += DocumentationGenerator.UNDEPLOY_PAGE_SUFFIX;
        }
        return deploymentLetterLink;
    }

    public List<Environment> getEnvironmentsForSystem(System system) {
        return environmentRepository.findEnvironmentsForSystem(system);
    }

    public List<DeploymentDto> getDeploymentsForSystemAndEnv(System system, Environment environment, int maxShow) {
        List<Deployment> deploymentList = deploymentRepository.findDeploymentForSystemAndEnvLimited(system, environment, maxShow);
        Map<UUID, String> componentPageUrls = componentPageUrls(deploymentList);
        return deploymentList.stream().map(deployment -> DeploymentDto.builder()
                        .deploymentId(deployment.getId().toString())
                        .component(deployment.getComponentVersion().getComponent().getName())
                        .componentPageUrl(componentPageUrls.get(deployment.getComponentVersion().getComponent().getId()))
                        .system(deployment.getComponentVersion().getComponent().getSystem().getName())
                        .startedAt(getStartedAtFormatted(deployment))
                        .duration(getDurationFormatted(deployment))
                        .version(deployment.getComponentVersion().getVersionName())
                        .versionControlUrl(deployment.getComponentVersion().getVersionControlUrl())
                        .deploymentLetterLink(createDeploymentLetterLink(deployment))
                        .startedBy(deployment.getStartedBy())
                        .state(deployment.getState().toString())
                        .deploymentTypes(getDeploymentTypesAsString(deployment.getDeploymentTypes()))
                        .build())
                .toList();
    }

    public List<DeploymentDto> getDeploymentsForEnv(Environment environment, ZonedDateTime minStartedAt, int maxShow) {
        List<Deployment> deploymentList = deploymentRepository.findDeploymentForEnvLimited(environment, minStartedAt, maxShow);
        Map<UUID, String> componentPageUrls = componentPageUrls(deploymentList);
        return deploymentList.stream().map(deployment -> DeploymentDto.builder()
                        .deploymentId(deployment.getId().toString())
                        .component(deployment.getComponentVersion().getComponent().getName())
                        .componentPageUrl(componentPageUrls.get(deployment.getComponentVersion().getComponent().getId()))
                        .system(deployment.getComponentVersion().getComponent().getSystem().getName())
                        .startedAt(getStartedAtFormatted(deployment))
                        .duration(getDurationFormatted(deployment))
                        .version(deployment.getComponentVersion().getVersionName())
                        .versionControlUrl(deployment.getComponentVersion().getVersionControlUrl())
                        .deploymentLetterLink(createDeploymentLetterLink(deployment))
                        .startedBy(deployment.getStartedBy())
                        .state(deployment.getState().toString())
                        .deploymentTypes(getDeploymentTypesAsString(deployment.getDeploymentTypes()))
                        .build())
                .toList();
    }

    public Optional<String> findComponentPageId(Component component) {
        return componentPageRepository.findByComponentId(component.getId()).map(ComponentPage::getPageId);
    }

    private String componentPageUrl(Component component) {
        return componentPageUrls(Set.of(component.getId())).get(component.getId());
    }

    private Map<UUID, String> componentPageUrls(List<Deployment> deployments) {
        return componentPageUrls(deployments.stream()
                .map(deployment -> deployment.getComponentVersion().getComponent().getId())
                .collect(Collectors.toSet()));
    }

    private Map<UUID, String> componentPageUrls(Set<UUID> componentIds) {
        if (componentIds.isEmpty()) {
            return Map.of();
        }
        List<ComponentPage> pages = componentPageRepository.findByComponentIdIn(componentIds);
        if (pages.isEmpty() || !StringUtils.hasText(confluenceProperties.getUrl())) {
            return Map.of();
        }
        String url = confluenceProperties.getUrl();
        int end = url.length();
        while (end > 0 && url.charAt(end - 1) == '/') {
            end--;
        }
        String baseUrl = url.substring(0, end);
        return pages.stream().collect(Collectors.toMap(ComponentPage::getComponentId,
                page -> baseUrl + "/pages/viewpage.action?pageId=" + page.getPageId()));
    }

    public List<Integer> getDeploymentsYearsForSystemAndEnv(System system, Environment environment) {
        return deploymentRepository.findAllDeploymentsYearsForSystemAndEnv(system, environment);
    }

    public List<DeploymentLetterPageDto> getDeploymentsForYearForSystemAndEnv(int year, System system, Environment environment) {
        List<Deployment> deploymentList = deploymentRepository.findAllDeploymentForSystemAndEnv(system, environment);
        return deploymentList.stream()
                .filter(deployment -> deployment.getStartedAt().getYear() == year)
                .map(this::createDeploymentLetterPageDto)
                .toList();
    }

    public DeploymentLetterPageDto createDeploymentLetterPageDto(Deployment deployment) {
        final DeploymentLetterPageDto.DeploymentLetterPageDtoBuilder dtoBuilder = DeploymentLetterPageDto.builder()
                .deploymentId(deployment.getId().toString())
                .externalId(deployment.getExternalId())
                .environmentName(deployment.getEnvironment().getName())
                .startedAt(getStartedAtFormatted(deployment))
                .endedAt(getEndedAtFormatted(deployment))
                .startedBy(deployment.getStartedBy())
                .state(deployment.getState().toString())
                .stateMessage(emptyStringForNull(deployment.getStateMessage()))
                .duration(getDurationFormatted(deployment))
                .componentName(deployment.getComponentVersion().getComponent().getName())
                .componentPageUrl(componentPageUrl(deployment.getComponentVersion().getComponent()))
                .version(deployment.getComponentVersion().getVersionName())
                .versionControlUrl(deployment.getComponentVersion().getVersionControlUrl())
                .links(getLinks(deployment))
                .properties(new TreeMap<>(deployment.getProperties()))
                .changeComment(getChangeLogComment(deployment))
                .changeComparedToVersion(getChangeLogComparedToVersion(deployment))
                .changeJiraIssueKeys(getChangeLogJiraIssueKeys(deployment))
                .deploymentStateTimestamp(deployment.getLastModified())
                .deploymentUnitType(deployment.getComponentVersion().getDeploymentUnit().getType().getLabel())
                .deploymentUnitCoordinates(formatCoordinates(deployment))
                .deploymentUnitRepositoryUrl(deployment.getComponentVersion().getDeploymentUnit().getArtifactRepositoryUrl())
                .sequence(deployment.getSequence().getLabel())
                .remedyChangeId(deployment.getRemedyChangeId())
                .remedyChangeLink(getRemedyChangeLink(deployment.getRemedyChangeId()))
                .buildJobLinks(buildJobLinkResolver.buildJobLinks(deployment.getComponentVersion().getDeploymentUnit(), deployment.getReferenceIdentifiers()))
                .deploymentTypes(getDeploymentTypesAsString(deployment.getDeploymentTypes()));

        final DeploymentTarget target = deployment.getTarget();
        if (target != null) {
            dtoBuilder
                    .targetType(target.getType())
                    .targetUrl(target.getUrl())
                    .targetDetails(target.getDetails());
        }

        return dtoBuilder.build();
    }

    private static String getDeploymentTypesAsString(Set<DeploymentType> deploymentTypes) {
        if (deploymentTypes.isEmpty()) {
            return "-";
        }
        return String.join(", ", deploymentTypes.stream().map(Enum::name).toList());
    }

    public DeploymentLetterPageDto createUndeploymentLetterPageDto(Deployment deployment) {
        final DeploymentLetterPageDto.DeploymentLetterPageDtoBuilder dtoBuilder = DeploymentLetterPageDto.builder()
                .deploymentId(deployment.getId().toString())
                .externalId(deployment.getExternalId())
                .environmentName(deployment.getEnvironment().getName())
                .startedAt(getStartedAtFormatted(deployment))
                .endedAt(getEndedAtFormatted(deployment))
                .startedBy(deployment.getStartedBy())
                .state(deployment.getState().toString())
                .stateMessage(emptyStringForNull(deployment.getStateMessage()))
                .duration(getDurationFormatted(deployment))
                .componentName(deployment.getComponentVersion().getComponent().getName())
                .componentPageUrl(componentPageUrl(deployment.getComponentVersion().getComponent()))
                .deploymentStateTimestamp(deployment.getLastModified())
                .deploymentUnitType(deployment.getComponentVersion().getDeploymentUnit().getType().getLabel())
                .deploymentUnitCoordinates(formatCoordinates(deployment))
                .deploymentUnitRepositoryUrl(deployment.getComponentVersion().getDeploymentUnit().getArtifactRepositoryUrl())
                .sequence(deployment.getSequence().getLabel())
                .remedyChangeId(deployment.getRemedyChangeId())
                .remedyChangeLink(getRemedyChangeLink(deployment.getRemedyChangeId()))
                .buildJobLinks(buildJobLinkResolver.buildJobLinks(deployment.getComponentVersion().getDeploymentUnit(), deployment.getReferenceIdentifiers()));

        return dtoBuilder.build();
    }

    private String getRemedyChangeLink(String remedyChangeId) {
        if (remedyChangeId == null) {
            return null;
        }
        return documentationGeneratorProperties.getRemedyChangeLinkRootUrlWithTrailingSlash() + remedyChangeId;
    }

    private String formatCoordinates(Deployment deployment) {
        String coordinates = deployment.getComponentVersion().getDeploymentUnit().getCoordinates();
        return coordinates.isEmpty() ? "Link" : coordinates;
    }

    private static String emptyStringForNull(String str) {
        return str == null ? "" : str;
    }

    private String getDurationFormatted(Deployment deployment) {
        if (deployment.getEndedAt() != null) {
            Duration duration = Duration.between(deployment.getStartedAt(), deployment.getEndedAt());
            long hours = duration.toHours();
            long minutes = duration.toMinutesPart();
            long seconds = duration.toSecondsPart();
            return "%02d:%02d:%02d".formatted(hours, minutes, seconds);
        } else {
            return "";
        }
    }

    private Set<String> getChangeLogJiraIssueKeys(Deployment deployment) {
        Changelog changelog = deployment.getChangelog();
        if (changelog != null) {
            return new HashSet<>(changelog.getJiraIssueKeys());
        } else return Set.of();
    }

    private String getChangeLogComparedToVersion(Deployment deployment) {
        Changelog changelog = deployment.getChangelog();
        if (changelog != null) {
            return changelog.getComparedToVersion();
        } else return "";
    }

    private String getChangeLogComment(Deployment deployment) {
        Changelog changelog = deployment.getChangelog();
        if (changelog != null) {
            return changelog.getComment();
        } else return "";
    }

    private List<LinkDto> getLinks(Deployment deployment) {
        return deployment.getLinks().stream()
                .sorted(Comparator.comparing(Link::getLabel))
                .map(link -> LinkDto.builder()
                        .linkLabel(link.getLabel())
                        .linkUrl(link.getUrl())
                        .build())
                .toList();
    }

    /**
     * Persists the generated SystemPage or update the Timestamp
     */
    @Transactional
    public void persistSystemPage(System system, String pageId, String parentPageId) {
        Optional<SystemPage> systemPageOpt = systemPageRepository.findSystemPageBySystemId(system.getId());
        systemPageOpt.ifPresentOrElse(systemPage -> {
            systemPage.setLastUpdatedAt(ZonedDateTime.now(ZoneId.systemDefault()));
            systemPage.setSystemPageId(pageId);
            systemPage.setParentPageId(parentPageId);
            systemPageRepository.save(systemPage);
        }, () -> {
            SystemPage systemPage = SystemPage.builder()
                    .id(UUID.randomUUID())
                    .systemId(system.getId())
                    .systemPageId(pageId)
                    .parentPageId(parentPageId)
                    .lastUpdatedAt(ZonedDateTime.now(ZoneId.systemDefault()))
                    .build();
            systemPageRepository.save(systemPage);
        });
    }

    @Transactional
    public void persistDeploymentHistoryPage(System system, Environment environment, String pageId,
                                             String parentPageId) {
        Optional<EnvironmentHistoryPage> environmentHistoryPageOpt = environmentHistoryPageRepository
                .findEnvironmentHistoryPageBySystemIdAndEnvironmentId(system.getId(), environment.getId());
        environmentHistoryPageOpt.ifPresentOrElse(environmentHistoryPage -> {
            environmentHistoryPage.setLastUpdatedAt(ZonedDateTime.now(ZoneId.systemDefault()));
            environmentHistoryPage.setPageId(pageId);
            environmentHistoryPage.setParentPageId(parentPageId);
            environmentHistoryPageRepository.save(environmentHistoryPage);
        }, () -> {
            EnvironmentHistoryPage environmentHistoryPage = EnvironmentHistoryPage.builder()
                    .id(UUID.randomUUID())
                    .systemId(system.getId())
                    .environmentId(environment.getId())
                    .pageId(pageId)
                    .parentPageId(parentPageId)
                    .lastUpdatedAt(ZonedDateTime.now(ZoneId.systemDefault()))
                    .build();
            environmentHistoryPageRepository.save(environmentHistoryPage);
        });
    }

    @Transactional
    public void persistDeploymentListPage(System system, Environment environment, String pageId, int year,
                                          String parentPageId) {
        Optional<DeploymentListPage> deploymentListPageOpt = deploymentListPageRepository
                .findDeploymentListPageBySystemIdAndEnvironmentIdAndYear(system.getId(), environment.getId(), year);

        deploymentListPageOpt.ifPresentOrElse(deploymentListPage -> {
            deploymentListPage.setLastUpdatedAt(ZonedDateTime.now(ZoneId.systemDefault()));
            deploymentListPage.setPageId(pageId);
            deploymentListPage.setParentPageId(parentPageId);
            deploymentListPageRepository.save(deploymentListPage);
        }, () -> {
            DeploymentListPage deploymentListPage = DeploymentListPage.builder()
                    .id(UUID.randomUUID())
                    .systemId(system.getId())
                    .environmentId(environment.getId())
                    .pageId(pageId)
                    .parentPageId(parentPageId)
                    .lastUpdatedAt(ZonedDateTime.now(ZoneId.systemDefault()))
                    .year(year)
                    .build();
            deploymentListPageRepository.save(deploymentListPage);
        });
    }

    @Transactional
    public void persistDeploymentPage(UUID deploymentId, String pageId, ZonedDateTime deploymentStateTimestamp) {
        Optional<DeploymentPage> deploymentPageOpt = deploymentPageRepository.findDeploymentPageByDeploymentId(deploymentId);

        deploymentPageOpt.ifPresentOrElse(deploymentPage -> {
            deploymentPage.setLastUpdatedAt(ZonedDateTime.now(ZoneId.systemDefault()));
            deploymentPage.setDeploymentStateTimestamp(deploymentStateTimestamp);
            deploymentPage.setPageId(pageId);
            deploymentPageRepository.save(deploymentPage);
        }, () -> {
            DeploymentPage deploymentPage = DeploymentPage.builder()
                    .id(UUID.randomUUID())
                    .deploymentId(deploymentId)
                    .pageId(pageId)
                    .lastUpdatedAt(ZonedDateTime.now(ZoneId.systemDefault()))
                    .deploymentStateTimestamp(deploymentStateTimestamp)
                    .build();
            deploymentPageRepository.save(deploymentPage);
        });
    }
}
