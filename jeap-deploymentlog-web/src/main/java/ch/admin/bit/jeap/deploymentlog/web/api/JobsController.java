package ch.admin.bit.jeap.deploymentlog.web.api;

import ch.admin.bit.jeap.deploymentlog.docgen.DocumentationGenerator;
import ch.admin.bit.jeap.deploymentlog.docgen.DocumentationTargetProperties;
import ch.admin.bit.jeap.deploymentlog.docgen.service.DocgenAsyncService;
import ch.admin.bit.jeap.deploymentlog.docgen.service.JiraRemoteLinkWriter;
import ch.admin.bit.jeap.deploymentlog.docgen.service.SchedulingService;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.DeploymentDigestProcessor;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

@RestController
@RequestMapping("/api/jobs")
@RequiredArgsConstructor
@Slf4j
public class JobsController {

    private final DocumentationGenerator documentationGenerator;
    private final SchedulingService schedulingService;
    private final DocgenAsyncService docgenAsyncService;
    private final DeploymentDigestProcessor deploymentDigestProcessor;
    private final DocumentationTargetProperties targets;
    private final JiraRemoteLinkWriter jiraRemoteLinkWriter;

    @PostMapping("/docgen")
    @Operation(summary = "Regenerate all Confluence Pages. For Testing/Developing only!",
            description = "Does nothing while the Confluence publication is off.")
    @PreAuthorize("hasRole('deploymentlog-write')")
    public ResponseEntity<Void> generateDocumentation() {
        if (!targets.isConfluenceEnabled()) {
            log.info("Confluence publication is off; not regenerating the Confluence pages");
            return new ResponseEntity<>(HttpStatus.CREATED);
        }
        documentationGenerator.generateAllPages();
        return new ResponseEntity<>(HttpStatus.CREATED);
    }

    @PostMapping("/docgen/system/{systemName}")
    @Operation(summary = "Regenerate all confluence pages for a system")
    @PreAuthorize("hasRole('deploymentlog-write')")
    public ResponseEntity<Void> generateDocumentationForSystem(@PathVariable("systemName") String systemName, @RequestParam(name = "year", required = false) Integer year) {
        docgenAsyncService.triggerDocgenForSystem(systemName, year);
        return new ResponseEntity<>(HttpStatus.CREATED);
    }

    @PostMapping("/docgen/deployment/{deploymentId}")
    @Operation(summary = "(Re)generate a page for a single deployment")
    @PreAuthorize("hasRole('deploymentlog-write')")
    public ResponseEntity<Void> generateDeploymentPage(@PathVariable UUID deploymentId) {
        docgenAsyncService.triggerDocgenForDeployment(deploymentId);
        return new ResponseEntity<>(HttpStatus.CREATED);
    }

    @PostMapping("/outdatedPageHousekeeping")
    @Operation(summary = "Run housekeeping (compatibility endpoint)")
    @PreAuthorize("hasRole('deploymentlog-write')")
    public ResponseEntity<Void> outdatedPageHousekeeping() {
        schedulingService.outdatedPageHousekeeping();
        return new ResponseEntity<>(HttpStatus.OK);
    }

    @PostMapping("/housekeeping")
    @Operation(summary = "Run Confluence page housekeeping and data retention")
    @PreAuthorize("hasRole('deploymentlog-write')")
    public ResponseEntity<Void> housekeeping() {
        schedulingService.housekeeping();
        return new ResponseEntity<>(HttpStatus.OK);
    }

    @PostMapping("/docgen/system/{systemName}/repairJiraLinks")
    @Operation(summary = "Repair stable Jira links to DeploymentLog issue pages for a system and date range",
    description = "With the links target doc-service, writes the links of the issues the system's deployments in the "
            + "range reference to their Doc Service page; otherwise to their Confluence page. Legacy per-deployment "
            + "links are not touched.",
    parameters = {
        @Parameter(name = "from", description = "Start date (incl) (format: yyyy-MM-dd)", required = true, example = "2025-01-01"),
        @Parameter(name = "to", description = "End date (excl) (format: yyyy-MM-dd)", required = true, example = "2025-01-20")
    })
    @PreAuthorize("hasRole('deploymentlog-write')")
    public ResponseEntity<Void> generateJiraLinksForSystem(@PathVariable("systemName") String systemName, @RequestParam("from") String from, @RequestParam("to") String to) {
        DateTimeFormatter dateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd");
        ZonedDateTime fromTime = LocalDate.parse(from, dateTimeFormatter).atStartOfDay(ZoneId.systemDefault());
        ZonedDateTime toTime = LocalDate.parse(to, dateTimeFormatter).atStartOfDay(ZoneId.systemDefault());
        if (targets.isLinksTargetDocService()) {
            jiraRemoteLinkWriter.triggerRepair(systemName, fromTime, toTime);
        } else {
            docgenAsyncService.triggerGenerateJiraLinksForSystem(systemName, fromTime, toTime);
        }
        return new ResponseEntity<>(HttpStatus.OK);
    }

    @PostMapping("/docs-api/digests")
    @Operation(summary = "Recompute the stored entity tags of the docs API deployment days in the background")
    @PreAuthorize("hasRole('deploymentlog-write')")
    public ResponseEntity<Void> recomputeDocsApiDigests() {
        deploymentDigestProcessor.recomputeAll();
        return new ResponseEntity<>(HttpStatus.ACCEPTED);
    }
}
