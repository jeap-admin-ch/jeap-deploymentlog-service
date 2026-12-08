package ch.admin.bit.jeap.deploymentlog.web.api.docs;

import ch.admin.bit.jeap.deploymentlog.docgen.view.DriftMarking;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentSequence;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentStagingType;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentState;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentType;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentUnitType;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.CurrentStateDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.DeploymentPayloadDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.JiraIssueRefDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.JiraProjectIndexDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.JiraProjectIssuesDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.ResourceRefDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.SystemIndexDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.VersionFlowsDto;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.TreeMap;

/**
 * Fixed payloads, serialized for {@link DocsApiPayloadShape}: what the mapper makes of them - escaping, times, absent
 * values, annotations - is part of the stored digests, so a change of their bytes, e.g. with a Jackson release,
 * recomputes the digests, and a Jackson release that leaves them unchanged does not. One of them with every value
 * set, one with every optional value absent.
 */
final class DocsApiPayloadSamples {

    private static final OffsetDateTime AT = OffsetDateTime.of(2026, 10, 20, 16, 12, 0, 123_456_789,
            ZoneOffset.ofHours(2));
    private static final String EXTERNAL_ID = "external-id";
    private static final String SYSTEM = "system";
    private static final String COMPONENT = "component";
    private static final String VERSION = "1.2.3";
    private static final String ISSUE_KEY = "PROJ-1";
    private static final String ENTITY_TAG = "\"sha256:00\"";
    // Characters a mapper may escape differently
    private static final String TEXT = "Zürich \"quoted\" <b>&amp;</b>\n\t\u2028 🚀";

    private DocsApiPayloadSamples() {
    }

    static List<Object> deploymentPayloads() {
        TreeMap<String, String> properties = new TreeMap<>();
        properties.put("key", TEXT);
        DeploymentPayloadDto complete = new DeploymentPayloadDto(EXTERNAL_ID, DeploymentPayloadDto.Kind.DEPLOYMENT,
                DeploymentState.FAILURE, TEXT, AT, AT.plusMinutes(4), "user", SYSTEM, COMPONENT, "REF",
                DeploymentSequence.REPEATED, List.of(DeploymentType.CODE, DeploymentType.CONFIG),
                DeploymentStagingType.RETRY, List.of("PROD"),
                new DeploymentPayloadDto.VersionDto(VERSION, AT.minusDays(1), "https://git.example.com/repo",
                        new DeploymentPayloadDto.DeploymentUnitDto(DeploymentUnitType.DOCKER_IMAGE,
                                "registry/image:1.2.3", "https://registry.example.com")),
                new DeploymentPayloadDto.TargetDto("CF", "https://target.example.com", TEXT),
                new DeploymentPayloadDto.RemedyChangeDto("CRQ000010381031", "https://remedy.example.com/CRQ1"),
                List.of(new DeploymentPayloadDto.LinkDto("label", "https://link.example.com")),
                properties, List.of("reference"),
                List.of(new DeploymentPayloadDto.LinkDto("Build", "https://ci.example.com/build/1")),
                new DeploymentPayloadDto.ChangelogDto(TEXT, "1.2.2",
                        List.of(new JiraIssueRefDto(ISSUE_KEY, "https://jira.example.com/browse/PROJ-1"))),
                ENTITY_TAG);
        DeploymentPayloadDto minimal = new DeploymentPayloadDto(EXTERNAL_ID, DeploymentPayloadDto.Kind.UNDEPLOYMENT,
                DeploymentState.STARTED, null, AT, null, "user", SYSTEM, COMPONENT, "REF",
                DeploymentSequence.UNDEPLOYED, List.of(), null, List.of(),
                new DeploymentPayloadDto.VersionDto(VERSION, null, null,
                        new DeploymentPayloadDto.DeploymentUnitDto(DeploymentUnitType.MAVEN_JAR, "group:artifact:1.2.3",
                                null)),
                null, null, List.of(), new TreeMap<>(), List.of(), List.of(), null, null);
        return List.of(complete, minimal);
    }

    static List<Object> indexPayloads() {
        ResourceRefDto reference = new ResourceRefDto(ENTITY_TAG, "/docs-api/systems/system/current-state");
        return List.of(
                new SystemIndexDto(List.of(new SystemIndexDto.SystemIndexEntryDto(SYSTEM, null, List.of("alias"),
                        List.of(new SystemIndexDto.ComponentRefDto(COMPONENT, true)), reference, reference))),
                new CurrentStateDto(SYSTEM, List.of(new CurrentStateDto.ComponentStateDto(COMPONENT, false,
                        List.of(new CurrentStateDto.EnvironmentStateDto("REF", VERSION, AT, EXTERNAL_ID,
                                DriftMarking.LOWER_NEXT_STAGE))))),
                new VersionFlowsDto(SYSTEM, List.of(new VersionFlowsDto.ComponentFlowsDto(COMPONENT,
                        List.of(new VersionFlowsDto.VersionFlowDto(VERSION, AT, null,
                                List.of(new JiraIssueRefDto(ISSUE_KEY, null)),
                                List.of(new VersionFlowsDto.FlowDeploymentDto(EXTERNAL_ID, "REF", AT,
                                        DeploymentState.SUCCESS, null, List.of("PROD")))))))),
                new JiraProjectIndexDto(List.of(new JiraProjectIndexDto.JiraProjectEntryDto("PROJ", 1, ENTITY_TAG,
                        "/docs-api/jira-projects/PROJ/issues"))),
                new JiraProjectIssuesDto("PROJ", List.of(new JiraProjectIssuesDto.JiraIssueDto(ISSUE_KEY, null,
                        new JiraProjectIssuesDto.StatusDto("REF", null),
                        new JiraProjectIssuesDto.LatestDeploymentDto(EXTERNAL_ID, AT), List.of(EXTERNAL_ID)))));
    }
}
