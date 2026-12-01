package ch.admin.bit.jeap.deploymentlog.mcp.tools;

import ch.admin.bit.jeap.mcp.McpToolException;
import org.junit.jupiter.api.Test;

import java.time.ZonedDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ToolParametersTest {

    @Test
    void requiredName_isTrimmed_andMustNotBeBlank() {
        assertThat(ToolParameters.requiredName("p", "  name ")).isEqualTo("name");
        assertInvalid(() -> ToolParameters.requiredName("p", null), "'p' is required");
        assertInvalid(() -> ToolParameters.requiredName("p", " \t "), "'p' is required");
    }

    @Test
    void optionalName_treatsBlankAsAbsent() {
        assertThat(ToolParameters.optionalName("p", null)).isNull();
        assertThat(ToolParameters.optionalName("p", "  ")).isNull();
        assertThat(ToolParameters.optionalName("p", " x ")).isEqualTo("x");
    }

    @Test
    void names_areLimitedInLength_andMustNotContainControlCharacters() {
        assertThat(ToolParameters.requiredName("p", "a".repeat(ToolParameters.MAX_NAME_LENGTH))).hasSize(255);
        assertInvalid(() -> ToolParameters.requiredName("p", "a".repeat(ToolParameters.MAX_NAME_LENGTH + 1)), "255");
        assertInvalid(() -> ToolParameters.optionalName("p", "a\nb"), "control characters");
    }

    @Test
    void paging_hasDefaultsAndBounds() {
        assertThat(ToolParameters.offset(null)).isZero();
        assertThat(ToolParameters.offset(7)).isEqualTo(7);
        assertInvalid(() -> ToolParameters.offset(-1), "offset");
        assertThat(ToolParameters.limit(null, 20, 100)).isEqualTo(20);
        assertThat(ToolParameters.limit(1, 20, 100)).isEqualTo(1);
        assertThat(ToolParameters.limit(100, 20, 100)).isEqualTo(100);
        assertInvalid(() -> ToolParameters.limit(0, 20, 100), "limit");
        assertInvalid(() -> ToolParameters.limit(101, 20, 100), "between 1 and 100");
    }

    @Test
    void offset_canBeCapped() {
        assertThat(ToolParameters.offset(10_000, 10_000)).isEqualTo(10_000);
        assertInvalid(() -> ToolParameters.offset(10_001, 10_000), "Narrow the filters");
    }

    @Test
    void timestamps_areIso8601WithOffset() {
        assertThat(ToolParameters.timestamp("from", " 2026-09-01T00:00:00+02:00 "))
                .isEqualTo(ZonedDateTime.parse("2026-09-01T00:00:00+02:00"));
        assertThat(ToolParameters.timestamp("from", null)).isNull();
        assertThat(ToolParameters.timestamp("from", " ")).isNull();
        assertInvalid(() -> ToolParameters.timestamp("from", "2026-09-01"), "'from' must be an ISO-8601 timestamp with offset");
        assertInvalid(() -> ToolParameters.timestamp("to", "2026-09-01T00:00:00"), "'to'");
    }

    @Test
    void jiraIssueKeys_areNormalizedToUpperCase_andMustBeIssueKeys() {
        assertThat(ToolParameters.jiraIssueKey("jiraIssue", " jeap-1234 ")).isEqualTo("JEAP-1234");
        assertThat(ToolParameters.jiraIssueKey("jiraIssue", null)).isNull();
        assertInvalid(() -> ToolParameters.jiraIssueKey("jiraIssue", "JEAP"), "must be a Jira issue key");
        assertInvalid(() -> ToolParameters.jiraIssueKey("jiraIssue", "JEAP-0"), "must be a Jira issue key");
        assertInvalid(() -> ToolParameters.jiraIssueKey("jiraIssue", "1JEAP-1"), "must be a Jira issue key");
    }

    private static void assertInvalid(Runnable call, String messagePart) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(McpToolException.class, e -> {
            assertThat(e.getCode()).isEqualTo("INVALID_PARAMETER");
            assertThat(e.getMessage()).contains(messagePart);
        });
    }
}
