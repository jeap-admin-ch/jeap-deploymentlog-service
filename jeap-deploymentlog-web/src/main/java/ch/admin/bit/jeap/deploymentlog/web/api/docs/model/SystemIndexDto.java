package ch.admin.bit.jeap.deploymentlog.web.api.docs.model;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

public record SystemIndexDto(@Schema(description = "Every system, by name") List<SystemIndexEntryDto> systems) {

    public record SystemIndexEntryDto(
            @Schema(example = "Autorisaziun") String name,
            @Schema(description = "The system group, null if the system is in none") String group,
            @Schema(description = "Further names the system is found by") List<String> aliases,
            @Schema(description = "Every component of the system, by name") List<ComponentRefDto> components,
            ResourceRefDto currentState,
            ResourceRefDto versionFlows) {
    }

    public record ComponentRefDto(
            @Schema(example = "autorisaziun-permit-scs") String name,
            boolean active) {
    }
}
