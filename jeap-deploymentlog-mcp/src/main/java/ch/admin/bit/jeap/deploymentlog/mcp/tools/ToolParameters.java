package ch.admin.bit.jeap.deploymentlog.mcp.tools;

import ch.admin.bit.jeap.mcp.McpToolException;

import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.regex.Pattern;

import static ch.admin.bit.jeap.deploymentlog.mcp.tools.ToolErrorCodes.INVALID_PARAMETER;

/**
 * Validation of the tool parameters. Names are trimmed; blank optional values count as absent.
 */
final class ToolParameters {

    /** Length of the name columns in the database. */
    static final int MAX_NAME_LENGTH = 255;
    /** The format of Jira issue keys, as validated by the REST API and the documentation generation. */
    private static final Pattern JIRA_ISSUE_KEY = Pattern.compile("[A-Z][A-Z0-9_]*-[1-9][0-9]*");

    private ToolParameters() {
    }

    static String requiredName(String parameter, String value) {
        String name = trimToNull(value);
        if (name == null) {
            throw invalid("Parameter '%s' is required and must not be blank.".formatted(parameter));
        }
        return checked(parameter, name);
    }

    static String optionalName(String parameter, String value) {
        String name = trimToNull(value);
        return name == null ? null : checked(parameter, name);
    }

    static long offset(Integer value) {
        if (value == null) {
            return 0;
        }
        if (value < 0) {
            throw invalid("Parameter 'offset' must not be negative.");
        }
        return value;
    }

    /**
     * A deep offset makes the database skip that many rows on every page, so it is capped; a caller paging that
     * far should narrow its filters instead.
     */
    static long offset(Integer value, long maxOffset) {
        long offset = offset(value);
        if (offset > maxOffset) {
            throw invalid("Parameter 'offset' must not be greater than %d. Narrow the filters, for example the time range with 'from' and 'to'."
                    .formatted(maxOffset));
        }
        return offset;
    }

    /**
     * An ISO-8601 timestamp with offset, e.g. {@code 2026-09-01T00:00:00+02:00}.
     */
    static ZonedDateTime timestamp(String parameter, String value) {
        String timestamp = optionalName(parameter, value);
        if (timestamp == null) {
            return null;
        }
        try {
            return ZonedDateTime.parse(timestamp);
        } catch (DateTimeParseException e) {
            throw invalid("Parameter '%s' must be an ISO-8601 timestamp with offset, e.g. 2026-09-01T00:00:00+02:00."
                    .formatted(parameter));
        }
    }

    /**
     * A Jira issue key, normalized to upper case like the stored keys.
     */
    static String jiraIssueKey(String parameter, String value) {
        String key = optionalName(parameter, value);
        if (key == null) {
            return null;
        }
        String normalized = key.toUpperCase(Locale.ROOT);
        if (!JIRA_ISSUE_KEY.matcher(normalized).matches()) {
            throw invalid("Parameter '%s' must be a Jira issue key, e.g. JEAP-1234.".formatted(parameter));
        }
        return normalized;
    }

    static int limit(Integer value, int defaultLimit, int maxLimit) {
        if (value == null) {
            return defaultLimit;
        }
        if (value < 1 || value > maxLimit) {
            throw invalid("Parameter 'limit' must be between 1 and %d.".formatted(maxLimit));
        }
        return value;
    }

    private static String checked(String parameter, String name) {
        if (name.length() > MAX_NAME_LENGTH) {
            throw invalid("Parameter '%s' must not be longer than %d characters.".formatted(parameter, MAX_NAME_LENGTH));
        }
        if (name.chars().anyMatch(Character::isISOControl)) {
            throw invalid("Parameter '%s' must not contain control characters.".formatted(parameter));
        }
        return name;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.strip();
        return trimmed.isEmpty() ? null : trimmed;
    }

    static McpToolException invalid(String message) {
        return new McpToolException(INVALID_PARAMETER, message);
    }
}
