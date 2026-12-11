package ch.admin.bit.jeap.deploymentlog.domain;

import java.time.ZonedDateTime;
import java.util.Optional;

public interface JiraIssueRemoteLinkRepository {

    /**
     * @return the URL last written into the issue's remote link, if one was written while the links target was the
     * Doc Service
     */
    Optional<String> findWrittenUrl(String issueKey);

    /**
     * Records that the issue's remote link now points to {@code url}.
     */
    void recordWritten(String issueKey, String url, ZonedDateTime writtenAt);
}
