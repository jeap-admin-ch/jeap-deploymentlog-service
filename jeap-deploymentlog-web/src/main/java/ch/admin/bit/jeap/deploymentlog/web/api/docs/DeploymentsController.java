package ch.admin.bit.jeap.deploymentlog.web.api.docs;

import ch.admin.bit.jeap.deploymentlog.domain.exception.DeploymentNotFoundException;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.DocsApiReader.TaggedRead;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.DeploymentDayDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.DeploymentDayIndexDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.DeploymentPayloadDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.WebRequest;

import java.time.LocalDate;

@RestController
@RequiredArgsConstructor
@SecurityRequirement(name = DocsApiConfiguration.SECURITY_SCHEME)
@Tag(name = "docs-api-deployments", description = "Every deployment and undeployment, by day, for the jEAP Doc Service")
@ApiResponse(responseCode = "304", description = "If-None-Match matched", content = @Content)
@ApiResponse(responseCode = "401", description = "No or invalid token", content = @Content)
@ApiResponse(responseCode = "403", description = "The token lacks the deployment-documentation read role",
        content = @Content)
public class DeploymentsController {

    private final DocsApiReader reader;
    private final DocsApiEtagSupport etagSupport;

    @GetMapping(value = DocsApiPaths.DEPLOYMENT_DAYS, produces = MediaType.APPLICATION_JSON_VALUE)
    @RequiresDeploymentDocumentationRead
    @Operation(summary = "Index: every day with deployments, with their number and the day's entity tag",
            description = "The tags are stored, so the index answers without assembling a deployment.")
    @ApiResponse(responseCode = "200", description = "The days",
            content = @Content(schema = @Schema(implementation = DeploymentDayIndexDto.class)))
    @ApiResponse(responseCode = "400", description = "from is no ISO date",
            content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class)))
    public ResponseEntity<byte[]> getDays(
            @Parameter(description = "The first day to list (ISO date); all days without it")
            @RequestParam(name = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            WebRequest request) {
        return etagSupport.respond(request, reader.readDayIndex(from));
    }

    @GetMapping(value = DocsApiPaths.DEPLOYMENT_DAYS + "/{day}", produces = MediaType.APPLICATION_JSON_VALUE)
    @RequiresDeploymentDocumentationRead
    @Operation(summary = "Every deployment that started on the day (Europe/Zurich), in full")
    @ApiResponse(responseCode = "200", description = "The day",
            content = @Content(schema = @Schema(implementation = DeploymentDayDto.class)))
    @ApiResponse(responseCode = "400", description = "day is no ISO date",
            content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "404", description = "No deployment started on the day",
            content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class)))
    public ResponseEntity<byte[]> getDay(
            @PathVariable("day") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate day,
            WebRequest request) throws DeploymentDayNotFoundException {
        TaggedRead<DeploymentDayDto> read = reader.readDay(day);
        if (etagSupport.notModified(request, read.etag())) {
            return null;
        }
        return etagSupport.respond(read.etag(), read.body());
    }

    @GetMapping(value = DocsApiPaths.DEPLOYMENTS + "/{externalId}", produces = MediaType.APPLICATION_JSON_VALUE)
    @RequiresDeploymentDocumentationRead
    @Operation(summary = "One deployment or undeployment, in full",
            description = "The same payload and entity tag as in the deployments of its day.")
    @ApiResponse(responseCode = "200", description = "The deployment",
            content = @Content(schema = @Schema(implementation = DeploymentPayloadDto.class)))
    @ApiResponse(responseCode = "404", description = "No deployment with that external ID",
            content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class)))
    public ResponseEntity<byte[]> getDeployment(@PathVariable("externalId") String externalId, WebRequest request)
            throws DeploymentNotFoundException {
        DeploymentPayloadDto deployment = reader.readDeployment(externalId);
        if (etagSupport.notModified(request, deployment.etag())) {
            return null;
        }
        return etagSupport.respond(deployment.etag(), deployment);
    }
}
