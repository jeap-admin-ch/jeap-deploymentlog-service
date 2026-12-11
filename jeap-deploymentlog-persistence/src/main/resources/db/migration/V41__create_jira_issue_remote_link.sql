-- The URL last written into the remote link of a Jira issue while the links target is the Doc Service, so that a link
-- is only written again when its URL changes. Unlike jira_issue_page.remote_link_page_id, it does not belong to the
-- Confluence page tracking and is kept when that goes away.
CREATE TABLE jira_issue_remote_link
(
    issue_key  VARCHAR(255)  NOT NULL PRIMARY KEY,
    url        VARCHAR(2048) NOT NULL,
    written_at TIMESTAMP     NOT NULL
);
