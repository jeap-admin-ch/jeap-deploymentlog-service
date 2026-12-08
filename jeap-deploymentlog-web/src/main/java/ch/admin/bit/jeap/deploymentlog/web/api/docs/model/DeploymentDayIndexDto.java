package ch.admin.bit.jeap.deploymentlog.web.api.docs.model;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDate;
import java.util.List;

public record DeploymentDayIndexDto(@Schema(description = "Every day with deployments, oldest first") List<DayDto> days) {

    public record DayDto(
            @Schema(description = "ISO date in Europe/Zurich, the day of the deployments' start") LocalDate day,
            @Schema(description = "The number of deployments that started on the day") int deployments,
            @Schema(description = "Byte-identical to the ETag header of the day", example = "\"sha256:41ab7c\"")
            String etag,
            @Schema(description = "Path of the day, with the service's context path and without scheme and host")
            String contentUrl) {
    }
}
