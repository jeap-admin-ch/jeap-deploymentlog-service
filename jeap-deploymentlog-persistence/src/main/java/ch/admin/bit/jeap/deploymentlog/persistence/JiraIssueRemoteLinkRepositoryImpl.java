package ch.admin.bit.jeap.deploymentlog.persistence;

import ch.admin.bit.jeap.deploymentlog.domain.JiraIssueRemoteLink;
import ch.admin.bit.jeap.deploymentlog.domain.JiraIssueRemoteLinkRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZonedDateTime;
import java.util.Optional;

@Component
@RequiredArgsConstructor
public class JiraIssueRemoteLinkRepositoryImpl implements JiraIssueRemoteLinkRepository {

    private final JpaJiraIssueRemoteLinkRepository repository;

    @Override
    @Transactional(readOnly = true)
    public Optional<String> findWrittenUrl(String issueKey) {
        return repository.findById(issueKey).map(JiraIssueRemoteLink::getUrl);
    }

    /**
     * Inserts or overwrites the issue's row without a find-then-insert, so that two instances recording the same new
     * issue at once do not violate its primary key: the second insert does nothing, and the update overwrites.
     */
    @Override
    @Transactional
    public void recordWritten(String issueKey, String url, ZonedDateTime writtenAt) {
        if (repository.insertIfAbsent(issueKey, url, writtenAt) == 0) {
            repository.update(issueKey, url, writtenAt);
        }
    }
}
