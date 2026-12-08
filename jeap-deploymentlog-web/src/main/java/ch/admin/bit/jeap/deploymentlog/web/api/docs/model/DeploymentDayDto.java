package ch.admin.bit.jeap.deploymentlog.web.api.docs.model;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDate;
import java.util.List;

public record DeploymentDayDto(
        LocalDate day,
        @Schema(description = "Every deployment that started on the day, in full, by start, then external ID")
        List<DeploymentPayloadDto> deployments) {
}
