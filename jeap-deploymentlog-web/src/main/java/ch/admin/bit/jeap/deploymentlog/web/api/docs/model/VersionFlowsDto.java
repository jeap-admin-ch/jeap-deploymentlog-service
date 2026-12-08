package ch.admin.bit.jeap.deploymentlog.web.api.docs.model;

import ch.admin.bit.jeap.deploymentlog.domain.DeploymentStagingType;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentState;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;
import java.util.List;

public record VersionFlowsDto(
        String system,
        @Schema(description = "Every component of the system, by name") List<ComponentFlowsDto> components) {

    public record ComponentFlowsDto(
            String name,
            @Schema(description = "Every version deployed on the stages of the version flows, latest first")
            List<VersionFlowDto> versions) {
    }

    public record VersionFlowDto(
            @Schema(example = "3.1-20261020133605") String name,
            OffsetDateTime latestDeploymentAt,
            @Schema(description = "ISO 8601 duration from the first successful deployment on the start stage to the "
                                  + "first on the end stage, null until the version reached both",
                    example = "PT4H12M") String latency,
            List<JiraIssueRefDto> jiraIssues,
            @Schema(description = "The code deployments of the version on the stages of the version flows, "
                                  + "latest first") List<FlowDeploymentDto> deployments) {
    }

    public record FlowDeploymentDto(
            String externalId,
            String environment,
            OffsetDateTime startedAt,
            DeploymentState state,
            @Schema(description = "null if the deployment was not classified") DeploymentStagingType stagingType,
            List<String> finalDeploymentEnvironments) {
    }
}
