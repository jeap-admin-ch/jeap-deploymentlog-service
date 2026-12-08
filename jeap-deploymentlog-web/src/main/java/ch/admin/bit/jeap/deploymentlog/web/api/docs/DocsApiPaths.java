package ch.admin.bit.jeap.deploymentlog.web.api.docs;

import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.util.UriUtils;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.function.Supplier;

/**
 * The routes of the docs API, kept in one place so that the controllers and the links the indexes carry derive from
 * the same constants.
 */
public final class DocsApiPaths {

    public static final String DOCS_API = "/docs-api";
    public static final String ENVIRONMENTS = DOCS_API + "/environments";
    public static final String SYSTEMS = DOCS_API + "/systems";
    public static final String DEPLOYMENT_DAYS = DOCS_API + "/deployment-days";
    public static final String DEPLOYMENTS = DOCS_API + "/deployments";
    public static final String JIRA_PROJECTS = DOCS_API + "/jira-projects";

    private static final ThreadLocal<String> BACKGROUND_CONTEXT_PATH = new ThreadLocal<>();

    private DocsApiPaths() {
    }

    /**
     * @return the path of a system's current state, with the service's context path and without host
     */
    static String currentStatePath(String systemName) {
        return contextPath() + SYSTEMS + "/" + encode(systemName) + "/current-state";
    }

    /**
     * @return the path of a system's version flows, with the service's context path and without host
     */
    static String versionFlowsPath(String systemName) {
        return contextPath() + SYSTEMS + "/" + encode(systemName) + "/version-flows";
    }

    /**
     * @return the path of a deployment day, with the service's context path and without host
     */
    static String deploymentDayPath(LocalDate day) {
        return contextPath() + DEPLOYMENT_DAYS + "/" + day;
    }

    /**
     * @return the path of a Jira project's issues, with the service's context path and without host
     */
    static String jiraProjectIssuesPath(String projectKey) {
        return contextPath() + JIRA_PROJECTS + "/" + encode(projectKey) + "/issues";
    }

    /**
     * Instances run under {@code server.servlet.context-path}, so a link without it would not resolve against the
     * base URL a consumer called. Taken from {@link #withContextPath}, which the background refresh of the indexes
     * uses outside a request (see {@link DocsApiIndexes}), else from the servlet context of the request: the
     * service's own context path, not the request's, which a forwarded prefix ({@code X-Forwarded-Prefix}) may
     * extend. A stored index and one computed per request thus carry the same links, and the same entity tag.
     */
    static String contextPath() {
        String background = BACKGROUND_CONTEXT_PATH.get();
        if (background != null) {
            return background;
        }
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes instanceof ServletRequestAttributes servletAttributes) {
            return normalized(servletAttributes.getRequest().getServletContext().getContextPath());
        }
        return "";
    }

    static String normalized(String contextPath) {
        if (contextPath == null) {
            return "";
        }
        int end = contextPath.length();
        while (end > 0 && contextPath.charAt(end - 1) == '/') {
            end--;
        }
        return contextPath.substring(0, end);
    }

    /**
     * Runs {@code task} on this thread with links under {@code configuredContextPath}
     * ({@code server.servlet.context-path}), as a request would have them.
     */
    static <T> T withContextPath(String configuredContextPath, Supplier<T> task) {
        BACKGROUND_CONTEXT_PATH.set(normalized(configuredContextPath));
        try {
            return task.get();
        } finally {
            BACKGROUND_CONTEXT_PATH.remove();
        }
    }

    static String encode(String pathSegment) {
        return UriUtils.encodePathSegment(pathSegment, StandardCharsets.UTF_8);
    }
}
