package ch.admin.bit.jeap.deploymentlog.web.api.docs.model;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;
import java.util.List;

public record JiraProjectIssuesDto(
        @Schema(example = "JEAP") String project,
        @Schema(description = "Every issue of the project a deployment's changelog names, by issue number")
        List<JiraIssueDto> issues) {

    public record JiraIssueDto(
            @Schema(example = "JEAP-7757") String key,
            @Schema(description = "The issue in Jira, null without a configured Jira URL") String url,
            StatusDto status,
            LatestDeploymentDto latestDeployment,
            @Schema(description = "The external IDs of every deployment naming the issue, oldest first")
            List<String> deployments) {
    }

    public record StatusDto(
            @Schema(description = "The highest stage a code deployment of the issue succeeded on, null if none did",
                    example = "REF") String reached,
            @Schema(description = "The highest stage above reached a code deployment of the issue failed on, null "
                                  + "if none did", example = "ABN") String failedHigher) {
    }

    public record LatestDeploymentDto(String externalId, OffsetDateTime startedAt) {
    }
}
