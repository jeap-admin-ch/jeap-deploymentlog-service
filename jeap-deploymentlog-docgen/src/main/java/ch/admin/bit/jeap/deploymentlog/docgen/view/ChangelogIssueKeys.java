package ch.admin.bit.jeap.deploymentlog.docgen.view;

import ch.admin.bit.jeap.deploymentlog.domain.Changelog;
import ch.admin.bit.jeap.deploymentlog.domain.Deployment;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * The Jira issue keys the changelogs of deployments name, normalized (trimmed, upper case), distinct and sorted.
 */
public final class ChangelogIssueKeys {

    private ChangelogIssueKeys() {
    }

    public static List<String> of(Collection<Deployment> deployments) {
        return deployments.stream()
                .map(Deployment::getChangelog)
                .filter(Objects::nonNull)
                .map(Changelog::getJiraIssueKeys)
                .filter(Objects::nonNull)
                .flatMap(Collection::stream)
                .filter(key -> key != null && !key.isBlank())
                .map(key -> key.trim().toUpperCase(Locale.ROOT))
                .distinct()
                .sorted()
                .toList();
    }
}
