package ch.admin.bit.jeap.deploymentlog.web.api.docs;

import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.EnvironmentsDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.WebRequest;

@RestController
@RequestMapping(value = DocsApiPaths.ENVIRONMENTS, produces = MediaType.APPLICATION_JSON_VALUE)
@RequiredArgsConstructor
@SecurityRequirement(name = DocsApiConfiguration.SECURITY_SCHEME)
@Tag(name = "docs-api-environments", description = "The environments, for the jEAP Doc Service")
public class EnvironmentsController {

    private final DocsApiReader reader;
    private final DocsApiEtagSupport etagSupport;

    @GetMapping
    @RequiresDeploymentDocumentationRead
    @Operation(summary = "The environments in staging order, and the start and end stage of the version flows")
    @ApiResponse(responseCode = "200", description = "The environments",
            content = @Content(schema = @Schema(implementation = EnvironmentsDto.class)))
    @ApiResponse(responseCode = "304", description = "If-None-Match matched", content = @Content)
    @ApiResponse(responseCode = "401", description = "No or invalid token", content = @Content)
    @ApiResponse(responseCode = "403", description = "The token lacks the deployment-documentation read role",
            content = @Content)
    public ResponseEntity<byte[]> getEnvironments(WebRequest request) {
        return etagSupport.respond(request, reader.readEnvironments());
    }
}
