package ch.admin.bit.jeap.deploymentlog.mcp.tools;

import ch.admin.bit.jeap.mcp.McpToolException;

import static ch.admin.bit.jeap.deploymentlog.mcp.tools.ToolErrorCodes.INVALID_PARAMETER;

/**
 * Validation of the tool parameters. Names are trimmed; blank optional values count as absent.
 */
final class ToolParameters {

    /** Length of the name columns in the database. */
    static final int MAX_NAME_LENGTH = 255;
    static final int DEFAULT_LIMIT = 100;
    static final int MAX_LIMIT = 500;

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

    static int limit(Integer value) {
        if (value == null) {
            return DEFAULT_LIMIT;
        }
        if (value < 1 || value > MAX_LIMIT) {
            throw invalid("Parameter 'limit' must be between 1 and %d.".formatted(MAX_LIMIT));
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
