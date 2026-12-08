package ch.admin.bit.jeap.deploymentlog.web.api.docs.model;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

public record EnvironmentsDto(
        @Schema(description = "Every environment, in staging order") List<EnvironmentDto> environments,
        @Schema(description = "The environment version flows start at, null if the version history is disabled",
                example = "DEV") String versionFlowStart,
        @Schema(description = "The environment version flows end at, null if the version history is disabled",
                example = "PROD") String versionFlowEnd) {

    public record EnvironmentDto(
            @Schema(example = "REF") String name,
            int stagingOrder,
            boolean development,
            boolean productive) {
    }
}
