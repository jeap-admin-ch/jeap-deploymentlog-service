package ch.admin.bit.jeap.deploymentlog.persistence;

import ch.admin.bit.jeap.deploymentlog.domain.JiraIssueRemoteLinkRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.test.context.ContextConfiguration;

import java.time.ZonedDateTime;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@ContextConfiguration(classes = PersistenceConfiguration.class)
class JiraIssueRemoteLinkRepositoryImplTest {

    @Autowired
    private JiraIssueRemoteLinkRepository repository;

    @Test
    void knowsNoUrlOfAnIssueWhoseLinkWasNeverWritten() {
        assertThat(repository.findWrittenUrl("JEAP-1")).isEmpty();
    }

    @Test
    void remembersTheUrlLastWrittenToAnIssue() {
        ZonedDateTime now = ZonedDateTime.now();
        repository.recordWritten("JEAP-1", "https://docs.example.com/changes/jeap/jeap-1/", now.minusDays(1));
        repository.recordWritten("JEAP-2", "https://docs.example.com/changes/jeap/jeap-2/", now.minusDays(1));

        repository.recordWritten("JEAP-1", "https://new-docs.example.com/changes/jeap/jeap-1/", now);

        assertThat(repository.findWrittenUrl("JEAP-1")).contains("https://new-docs.example.com/changes/jeap/jeap-1/");
        assertThat(repository.findWrittenUrl("JEAP-2")).contains("https://docs.example.com/changes/jeap/jeap-2/");
    }
}
