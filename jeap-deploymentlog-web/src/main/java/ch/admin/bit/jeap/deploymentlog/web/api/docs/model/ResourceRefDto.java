package ch.admin.bit.jeap.deploymentlog.web.api.docs.model;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A resource an index names: where to read it, and the entity tag it currently answers with.
 */
public record ResourceRefDto(
        @Schema(description = "Byte-identical to the ETag header of the resource", example = "\"sha256:41ab7c\"")
        String etag,
        @Schema(description = "Path of the resource, with the service's context path and without scheme and host")
        String contentUrl) {
}
