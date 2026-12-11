package ch.admin.bit.jeap.deploymentlog.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.ZonedDateTime;

/**
 * The URL last written into the remote link of a Jira issue that points to the Doc Service, so that the link is only
 * written again when its URL changes. One per issue, keyed by the normalized issue key. Written only by
 * {@link JiraIssueRemoteLinkRepository#recordWritten}, as an upsert.
 */
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class JiraIssueRemoteLink {

    @Id
    private String issueKey;

    @Column(nullable = false)
    private String url;

    @Column(nullable = false)
    private ZonedDateTime writtenAt;
}
