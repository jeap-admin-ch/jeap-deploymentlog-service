package ch.admin.bit.jeap.deploymentlog.web.api.docs.model;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

public record JiraProjectIndexDto(
        @Schema(description = "Every Jira project a deployment's changelog names an issue of, by key")
        List<JiraProjectEntryDto> projects) {

    public record JiraProjectEntryDto(
            @Schema(example = "JEAP") String key,
            @Schema(description = "The number of the project's issues deployments name") int issues,
            @Schema(description = "Byte-identical to the ETag header of the project's issues",
                    example = "\"sha256:41ab7c\"") String etag,
            @Schema(description = "Path of the project's issues, with the service's context path and without "
                                  + "scheme and host") String contentUrl) {
    }
}
