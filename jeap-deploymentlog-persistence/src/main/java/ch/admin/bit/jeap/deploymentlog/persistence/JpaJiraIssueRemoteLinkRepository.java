package ch.admin.bit.jeap.deploymentlog.persistence;

import ch.admin.bit.jeap.deploymentlog.domain.JiraIssueRemoteLink;
import org.springframework.data.repository.CrudRepository;

interface JpaJiraIssueRemoteLinkRepository extends CrudRepository<JiraIssueRemoteLink, String> {
}
