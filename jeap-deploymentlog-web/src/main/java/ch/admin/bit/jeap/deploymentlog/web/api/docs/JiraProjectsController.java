package ch.admin.bit.jeap.deploymentlog.web.api.docs;

import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.JiraProjectIndexDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.JiraProjectIssuesDto;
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
@RequestMapping(value = DocsApiPaths.JIRA_PROJECTS, produces = MediaType.APPLICATION_JSON_VALUE)
@RequiredArgsConstructor
@SecurityRequirement(name = DocsApiConfiguration.SECURITY_SCHEME)
@Tag(name = "docs-api-jira-projects", description = "The Jira issues deployments name, for the jEAP Doc Service")
@ApiResponse(responseCode = "304", description = "If-None-Match matched", content = @Content)
@ApiResponse(responseCode = "401", description = "No or invalid token", content = @Content)
@ApiResponse(responseCode = "403", description = "The token lacks the deployment-documentation read role",
        content = @Content)
public class JiraProjectsController {

    private final DocsApiReader reader;
    private final DocsApiEtagSupport etagSupport;
    private final DocsApiIndexes indexes;

    @GetMapping
    @RequiresDeploymentDocumentationRead
    @Operation(summary = "Index: every Jira project a deployment names an issue of, with the entity tag of its issues",
            description = "Not limited to an activity period.")
    @ApiResponse(responseCode = "200", description = "The Jira projects",
            content = @Content(schema = @Schema(implementation = JiraProjectIndexDto.class)))
    public ResponseEntity<byte[]> getJiraProjects(WebRequest request) {
        return etagSupport.respond(request, indexes.jiraProjects());
    }

    @GetMapping("/{project}/issues")
    @RequiresDeploymentDocumentationRead
    @Operation(summary = "Every issue of the project deployments name, with how far its code got, its latest "
                         + "deployment and the deployments naming it",
            description = "The project key is matched ignoring case. Not limited to an activity period.")
    @ApiResponse(responseCode = "200", description = "The project's issues",
            content = @Content(schema = @Schema(implementation = JiraProjectIssuesDto.class)))
    @ApiResponse(responseCode = "404", description = "No deployment names an issue of the project",
            content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class)))
    public ResponseEntity<byte[]> getJiraProjectIssues(@PathVariable("project") String projectKey,
                                                       WebRequest request) throws JiraProjectNotFoundException {
        return etagSupport.respond(request, reader.readJiraProjectIssues(projectKey));
    }
}
