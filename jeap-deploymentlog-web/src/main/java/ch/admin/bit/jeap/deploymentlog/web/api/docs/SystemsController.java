package ch.admin.bit.jeap.deploymentlog.web.api.docs;

import ch.admin.bit.jeap.deploymentlog.domain.exception.SystemNotFoundException;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.CurrentStateDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.SystemIndexDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.VersionFlowsDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.WebRequest;

@RestController
@RequestMapping(value = DocsApiPaths.SYSTEMS, produces = MediaType.APPLICATION_JSON_VALUE)
@RequiredArgsConstructor
@SecurityRequirement(name = DocsApiConfiguration.SECURITY_SCHEME)
@Tag(name = "docs-api-systems", description = "The systems, their current state and version flows, for the jEAP Doc Service")
@ApiResponse(responseCode = "304", description = "If-None-Match matched", content = @Content)
@ApiResponse(responseCode = "401", description = "No or invalid token", content = @Content)
@ApiResponse(responseCode = "403", description = "The token lacks the deployment-documentation read role",
        content = @Content)
public class SystemsController {

    private final DocsApiReader reader;
    private final DocsApiEtagSupport etagSupport;
    private final DocsApiIndexes indexes;

    @GetMapping
    @RequiresDeploymentDocumentationRead
    @Operation(summary = "Index: every system with its group, aliases and components, and the entity tags of its "
                         + "current state and version flows")
    @ApiResponse(responseCode = "200", description = "The systems",
            content = @Content(schema = @Schema(implementation = SystemIndexDto.class)))
    public ResponseEntity<byte[]> getSystems(WebRequest request) {
        return etagSupport.respond(request, indexes.systems());
    }

    @GetMapping("/{system}/current-state")
    @RequiresDeploymentDocumentationRead
    @Operation(summary = "Per component and environment: the deployed version, its deployment and the drift marking",
            description = "The system is matched by its exact name, then by name ignoring case, then by alias.")
    @ApiResponse(responseCode = "200", description = "The current state",
            content = @Content(schema = @Schema(implementation = CurrentStateDto.class)))
    @ApiResponse(responseCode = "404", description = "No system of that name or alias",
            content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "409", description = "No system of exactly that name, and several of it ignoring case",
            content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class)))
    public ResponseEntity<byte[]> getCurrentState(@PathVariable("system") String systemName, WebRequest request)
            throws SystemNotFoundException {
        return etagSupport.respond(request, reader.readCurrentState(systemName));
    }

    @GetMapping("/{system}/version-flows")
    @RequiresDeploymentDocumentationRead
    @Operation(summary = "Every version of every component of the system, with latency, Jira issues and its "
                         + "deployments",
            description = "The system is matched by its exact name, then by name ignoring case, then by alias. No "
                          + "display limit applies.")
    @ApiResponse(responseCode = "200", description = "The version flows",
            content = @Content(schema = @Schema(implementation = VersionFlowsDto.class)))
    @ApiResponse(responseCode = "404", description = "No system of that name or alias",
            content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "409", description = "No system of exactly that name, and several of it ignoring case",
            content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class)))
    public ResponseEntity<byte[]> getVersionFlows(@PathVariable("system") String systemName, WebRequest request)
            throws SystemNotFoundException {
        return etagSupport.respond(request, reader.readVersionFlows(systemName));
    }
}
