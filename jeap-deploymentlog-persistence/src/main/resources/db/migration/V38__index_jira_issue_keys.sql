-- Jira issue keys are normalized (trimmed, upper case) by DeploymentService when a deployment is recorded. Normalize
-- the keys recorded before, so the queries on the issue key can compare the stored key directly and use an index,
-- instead of upper(trim(issue_key)), which neither uses an index nor has statistics for the query planner.

-- 1. Drop the rows that would collide with an equivalent key of the same changelog once normalized: an unnormalized
--    key is dropped if its normalized form is stored as well, or if another unnormalized variant sorts before it.
DELETE FROM changelog_jira_issue cji
WHERE cji.issue_key <> UPPER(TRIM(cji.issue_key))
  AND EXISTS (SELECT 1
              FROM changelog_jira_issue other
              WHERE other.changelog = cji.changelog
                AND other.issue_key <> cji.issue_key
                AND UPPER(TRIM(other.issue_key)) = UPPER(TRIM(cji.issue_key))
                AND (other.issue_key = UPPER(TRIM(other.issue_key)) OR other.issue_key < cji.issue_key));

-- 2. Normalize the remaining keys
UPDATE changelog_jira_issue
SET issue_key = UPPER(TRIM(issue_key))
WHERE issue_key <> UPPER(TRIM(issue_key));

-- 3. Find the changelogs of an issue key, and the deployments of a changelog
CREATE INDEX changelog_jira_issue_issue_key_idx ON changelog_jira_issue (issue_key);
CREATE INDEX deployment_changelog_id_idx ON deployment (changelog_id);
