package ch.admin.bit.jeap.deploymentlog.docgen;

import lombok.extern.slf4j.Slf4j;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.List;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
public final class JiraIssueKey {

    private static final Pattern PATTERN = Pattern.compile("^([A-Z][A-Z\\d_]*)-([1-9]\\d*)$");
    private static final Pattern PROJECT_KEY = Pattern.compile("^[A-Z][A-Z\\d_]*$");
    private static final int WARNED_INVALID_KEYS_LIMIT = 256;
    private static final Map<String, Boolean> WARNED_INVALID_KEYS = new LinkedHashMap<>(
            WARNED_INVALID_KEYS_LIMIT + 1, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
            return size() > WARNED_INVALID_KEYS_LIMIT;
        }
    };

    private JiraIssueKey() {
    }

    /**
     * Whether {@code normalizedKey} can be the project of an issue key, e.g. a key a caller asks for. Unlike
     * {@link #parse}, it logs nothing: the value is not stored data.
     */
    public static boolean isProjectKey(String normalizedKey) {
        return normalizedKey != null && PROJECT_KEY.matcher(normalizedKey).matches();
    }

    /**
     * @return the valid keys of a deployment's changelog, parsed; invalid ones are left out with a warning
     */
    public static List<Parsed> parseAll(Collection<String> rawKeys) {
        if (rawKeys == null) {
            return List.of();
        }
        return rawKeys.stream().map(JiraIssueKey::parse).flatMap(Optional::stream).distinct().toList();
    }

    public static Optional<Parsed> parse(String rawKey) {
        String normalized = rawKey == null ? "" : rawKey.trim().toUpperCase(Locale.ROOT);
        Matcher matcher = PATTERN.matcher(normalized);
        if (!matcher.matches()) {
            warnOnce(normalized, rawKey);
            return Optional.empty();
        }
        return Optional.of(new Parsed(normalized, matcher.group(1)));
    }

    private static void warnOnce(String normalizedKey, String rawKey) {
        synchronized (WARNED_INVALID_KEYS) {
            if (WARNED_INVALID_KEYS.put(normalizedKey, Boolean.TRUE) == null) {
                log.warn("Skipping syntactically invalid Jira issue key: {}", safeForLog(rawKey));
            }
        }
    }

    private static String safeForLog(String value) {
        if (value == null) {
            return "<null>";
        }
        String sanitized = value.replaceAll("[\\r\\n\\t]", " ");
        return sanitized.length() <= 80 ? sanitized : sanitized.substring(0, 80) + "...";
    }

    public record Parsed(String issueKey, String projectKey) {
    }
}
