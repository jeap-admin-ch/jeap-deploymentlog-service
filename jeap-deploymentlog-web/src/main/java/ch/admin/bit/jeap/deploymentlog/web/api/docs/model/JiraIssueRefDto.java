package ch.admin.bit.jeap.deploymentlog.web.api.docs.model;

import io.swagger.v3.oas.annotations.media.Schema;

public record JiraIssueRefDto(
        @Schema(example = "DAZITSUV-8379") String key,
        @Schema(description = "The issue in Jira, null without a configured Jira URL",
                example = "https://jira.example.com/browse/DAZITSUV-8379") String url) {
}
