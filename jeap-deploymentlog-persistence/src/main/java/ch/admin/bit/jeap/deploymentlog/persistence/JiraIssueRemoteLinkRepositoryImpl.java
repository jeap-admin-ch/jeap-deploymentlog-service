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

    @Override
    @Transactional
    public void recordWritten(String issueKey, String url, ZonedDateTime writtenAt) {
        repository.findById(issueKey).ifPresentOrElse(
                link -> link.rewritten(url, writtenAt),
                () -> repository.save(JiraIssueRemoteLink.written(issueKey, url, writtenAt)));
    }
}
