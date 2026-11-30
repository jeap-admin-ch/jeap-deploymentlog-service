package ch.admin.bit.jeap.deploymentlog.mcp.tools;

import ch.admin.bit.jeap.mcp.McpToolException;
import org.junit.jupiter.api.Test;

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

    private static void assertInvalid(Runnable call, String messagePart) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(McpToolException.class, e -> {
            assertThat(e.getCode()).isEqualTo("INVALID_PARAMETER");
            assertThat(e.getMessage()).contains(messagePart);
        });
    }
}
