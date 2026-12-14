package ch.admin.bit.jeap.deploymentlog.mcp.tools;

/**
 * Stable business error codes of the Deployment Log MCP tools, returned in the {@code code} of a failed tool call.
 * The generic codes of the jEAP MCP starter ({@code TIMEOUT}, {@code CAPACITY_EXCEEDED}, {@code INTERNAL_ERROR}, ...)
 * can occur in addition.
 */
public final class ToolErrorCodes {

    /** A parameter is missing, blank, too long or out of range. */
    public static final String INVALID_PARAMETER = "INVALID_PARAMETER";
    /** No system with the given name or alias. */
    public static final String SYSTEM_NOT_FOUND = "SYSTEM_NOT_FOUND";
    /** Several systems have the given name ignoring case and none has it exactly. */
    public static final String AMBIGUOUS_SYSTEM_NAME = "AMBIGUOUS_SYSTEM_NAME";
    /** No component with the given name (in the given system). */
    public static final String COMPONENT_NOT_FOUND = "COMPONENT_NOT_FOUND";
    /** The component name exists in several systems and no system was given. */
    public static final String AMBIGUOUS_COMPONENT = "AMBIGUOUS_COMPONENT";
    /** No environment with the given name. */
    public static final String ENVIRONMENT_NOT_FOUND = "ENVIRONMENT_NOT_FOUND";
    /** The Deployment Log database could not be read; the call can be retried later. */
    public static final String SOURCE_UNAVAILABLE = "SOURCE_UNAVAILABLE";

    private ToolErrorCodes() {
    }
}
