package ch.admin.bit.jeap.deploymentlog.web.api.docs.model;

import ch.admin.bit.jeap.deploymentlog.domain.DeploymentSequence;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentStagingType;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentState;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentType;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentUnitType;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.SortedMap;

/**
 * One deployment or undeployment, in full - the same in {@code deployments/{externalId}} and in a day.
 */
public record DeploymentPayloadDto(
        String externalId,
        Kind kind,
        DeploymentState state,
        @Schema(description = "The message of the final state, null without one") String message,
        OffsetDateTime startedAt,
        @Schema(description = "null while the deployment runs") OffsetDateTime endedAt,
        String startedBy,
        String system,
        String component,
        String environment,
        DeploymentSequence sequence,
        List<DeploymentType> deploymentTypes,
        @Schema(description = "null if the deployment was not classified") DeploymentStagingType stagingType,
        List<String> finalDeploymentEnvironments,
        VersionDto version,
        @Schema(description = "null without a target") TargetDto target,
        @Schema(description = "null without a Remedy change") RemedyChangeDto remedyChange,
        List<LinkDto> links,
        SortedMap<String, String> properties,
        @Schema(description = "The reference identifiers of the deployment") List<String> references,
        @Schema(description = "The build jobs that built the deployed version, joined by coordinates and references; "
                              + "a link published after the deployment shows as well") List<LinkDto> buildJobLinks,
        @Schema(description = "null without a changelog") ChangelogDto changelog,
        @Schema(description = "The entity tag of this payload, byte-identical to the ETag header of "
                              + "deployments/{externalId}", example = "\"sha256:9b1f\"") String etag) {

    public enum Kind {DEPLOYMENT, UNDEPLOYMENT}

    public DeploymentPayloadDto withEtag(String newEtag) {
        return new DeploymentPayloadDto(externalId, kind, state, message, startedAt, endedAt, startedBy, system,
                component, environment, sequence, deploymentTypes, stagingType, finalDeploymentEnvironments, version,
                target, remedyChange, links, properties, references, buildJobLinks, changelog, newEtag);
    }

    public record VersionDto(String name, OffsetDateTime committedAt, String versionControlUrl,
                             DeploymentUnitDto deploymentUnit) {
    }

    public record DeploymentUnitDto(DeploymentUnitType type, String coordinates, String artifactRepositoryUrl) {
    }

    public record TargetDto(String type, String url, String details) {
    }

    public record RemedyChangeDto(
            @Schema(example = "CRQ000010381031") String id,
            @Schema(description = "null without a configured remedy-change-link-root-url; then shown as text")
            String url) {
    }

    public record LinkDto(String label, String url) {
    }

    public record ChangelogDto(String comment, String comparedToVersion, List<JiraIssueRefDto> jiraIssues) {
    }
}
