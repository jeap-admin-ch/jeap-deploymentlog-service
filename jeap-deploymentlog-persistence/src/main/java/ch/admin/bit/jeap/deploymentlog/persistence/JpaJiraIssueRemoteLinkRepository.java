package ch.admin.bit.jeap.deploymentlog.persistence;

import ch.admin.bit.jeap.deploymentlog.domain.JiraIssueRemoteLink;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.CrudRepository;
import org.springframework.data.repository.query.Param;

import java.time.ZonedDateTime;

interface JpaJiraIssueRemoteLinkRepository extends CrudRepository<JiraIssueRemoteLink, String> {

    /**
     * Inserts the issue's row unless it exists, also when another instance inserts it at the same time.
     *
     * @return 1 if inserted, 0 if the row existed
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            insert into jira_issue_remote_link (issue_key, url, written_at)
            values (:issueKey, :url, :writtenAt)
            on conflict do nothing
            """, nativeQuery = true)
    int insertIfAbsent(@Param("issueKey") String issueKey, @Param("url") String url,
                       @Param("writtenAt") ZonedDateTime writtenAt);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update JiraIssueRemoteLink l set l.url = :url, l.writtenAt = :writtenAt where l.issueKey = :issueKey")
    int update(@Param("issueKey") String issueKey, @Param("url") String url,
               @Param("writtenAt") ZonedDateTime writtenAt);
}
