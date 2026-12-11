package ch.admin.bit.jeap.deploymentlog.docgen;

import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * The URLs of the Doc Service's deployment site that the Deployment Log Service links to. They follow the site's
 * conventions, which both services share:
 * <ul>
 *     <li>a deployment's details: the details URL prefix with the external ID appended, percent-encoded as a query
 *     value</li>
 *     <li>a Jira issue's page: {@code changes/<project>/<issue>/} below the site URL, each segment a slug of the
 *     key</li>
 * </ul>
 */
@Component
public class DocServiceLinks {

    private static final String CHANGES_SEGMENT = "changes/";
    private static final char[] HEX = "0123456789ABCDEF".toCharArray();
    private static final Pattern COMBINING_MARKS = Pattern.compile("\\p{M}++");
    private static final Pattern NOT_SLUG_CHARACTERS = Pattern.compile("[^a-z0-9]++");
    private static final Pattern LEADING_OR_TRAILING_HYPHENS = Pattern.compile("(?:^-+)|(?:-+$)");

    private final DocServiceProperties properties;

    public DocServiceLinks(DocServiceProperties properties) {
        this.properties = properties;
    }

    /**
     * @return the URL of the deployment's details on the deployment site
     */
    public String deploymentDetailsUrl(String externalId) {
        return properties.getDetailsUrlPrefix() + queryValue(externalId);
    }

    /**
     * @param issueKey a parsed Jira issue key, e.g. {@code JEAP-42} of the project {@code JEAP}
     * @return the URL of the issue's page on the deployment site
     */
    public String jiraIssuePageUrl(JiraIssueKey.Parsed issueKey) {
        return withTrailingSlash(properties.getSiteUrl()) + CHANGES_SEGMENT + slug(issueKey.projectKey()) + "/"
                + slug(issueKey.issueKey()) + "/";
    }

    /**
     * Percent-encodes a value for a query: every byte of its UTF-8 form except the letters, the digits and
     * {@code -_.~}, as the Doc Service encodes it in its own links.
     */
    static String queryValue(String value) {
        StringBuilder encoded = new StringBuilder(value.length() + 16);
        for (byte b : value.getBytes(StandardCharsets.UTF_8)) {
            int c = b & 0xff;
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                    || c == '-' || c == '_' || c == '.' || c == '~') {
                encoded.append((char) c);
            } else {
                encoded.append('%').append(HEX[c >> 4]).append(HEX[c & 0xf]);
            }
        }
        return encoded.toString();
    }

    /**
     * The path segment the Doc Service makes of a name: accents removed, lower case, every run of other characters
     * than letters and digits a hyphen, no hyphen at either end. {@code JEAP_X-12} becomes {@code jeap-x-12}.
     */
    static String slug(String name) {
        String folded = COMBINING_MARKS.matcher(Normalizer.normalize(name, Normalizer.Form.NFKD)).replaceAll("");
        String hyphenated = NOT_SLUG_CHARACTERS.matcher(folded.toLowerCase(Locale.ROOT)).replaceAll("-");
        return LEADING_OR_TRAILING_HYPHENS.matcher(hyphenated).replaceAll("");
    }

    private static String withTrailingSlash(String url) {
        return url.endsWith("/") ? url : url + "/";
    }
}
