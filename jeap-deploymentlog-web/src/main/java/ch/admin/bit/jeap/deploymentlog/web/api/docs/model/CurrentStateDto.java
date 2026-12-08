package ch.admin.bit.jeap.deploymentlog.web.api.docs.model;

import ch.admin.bit.jeap.deploymentlog.docgen.view.DriftMarking;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;
import java.util.List;

public record CurrentStateDto(
        String system,
        @Schema(description = "Every component with a deployment state, by name") List<ComponentStateDto> components) {

    public record ComponentStateDto(
            String name,
            boolean active,
            @Schema(description = "The environments of the system the component is deployed to, in staging order; "
                                  + "an undeployed component has no entry for that environment")
            List<EnvironmentStateDto> environments) {
    }

    public record EnvironmentStateDto(
            @Schema(example = "PROD") String environment,
            @Schema(example = "3.1-20261020133605") String version,
            @Schema(description = "Start of the deployment that brought the version") OffsetDateTime deployedAt,
            String externalId,
            @Schema(description = "How the version relates to the next stage") DriftMarking drift) {
    }
}
