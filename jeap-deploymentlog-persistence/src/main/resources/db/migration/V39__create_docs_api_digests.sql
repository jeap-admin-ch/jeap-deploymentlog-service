-- Entity tags of the docs API's deployment days, so that the day index does not assemble every deployment on every
-- request. Every write that changes a deployment payload queues the deployment (or, if it was deleted, its day) in
-- docs_digest_pending, in its own transaction; one processor at a time turns the queue into digests after the commit.

-- The digest of each deployment's docs API payload, with the day (Europe/Zurich) of its start, and the deployment's
-- last_modified it was computed for: a start finds the deployments changed since (e.g. by an instance of a version
-- without the docs API) by comparing the two. A day's digests are ordered by the deployment's own started_at, exactly
-- as the day is read.
CREATE TABLE docs_deployment_digest
(
    deployment_id UUID         NOT NULL
        CONSTRAINT docs_deployment_digest_pkey PRIMARY KEY
        CONSTRAINT docs_deployment_digest_deployment_fk REFERENCES deployment ON DELETE CASCADE,
    deployment_day DATE         NOT NULL,
    external_id   VARCHAR(255) NOT NULL,
    digest        VARCHAR(80)  NOT NULL,
    deployment_last_modified TIMESTAMP NOT NULL
);

CREATE INDEX docs_deployment_digest_day_idx ON docs_deployment_digest (deployment_day);

-- Per day: the number of deployments and the digest over their digests, the day's entity tag
CREATE TABLE docs_deployment_day
(
    deployment_day DATE        NOT NULL
        CONSTRAINT docs_deployment_day_pkey PRIMARY KEY,
    deployments INTEGER     NOT NULL,
    digest      VARCHAR(80) NOT NULL
);

-- The payload version and the configuration (Jira and Remedy URLs) the digests were computed for; a different one makes
-- the service recompute them all. One row, seeded here so that concurrent starts only ever update (and lock) it.
-- payload_version is compared numerically: an instance of an older version neither overwrites nor processes the
-- digests of a newer one.
CREATE TABLE docs_digest_state
(
    id              INTEGER     NOT NULL
        CONSTRAINT docs_digest_state_pkey PRIMARY KEY,
    payload_version INTEGER     NOT NULL,
    fingerprint     VARCHAR(80) NOT NULL
);

INSERT INTO docs_digest_state (id, payload_version, fingerprint)
VALUES (1, 0, '');

-- Deployments whose digest is to be recomputed, systems whose deployments are to be (expanded by the processor, not by
-- the write), or days to recompute whose deployment was deleted. Append only: the processor deletes exactly the rows it
-- read, so a change committed while it runs stays queued. No foreign key: a queued deployment may be deleted before it
-- is processed. attempts counts the runs an entry failed in, next_attempt_at postpones its retry (exponential backoff);
-- past a limit of attempts, it is set aside until the next start.
CREATE TABLE docs_digest_pending
(
    id             BIGINT GENERATED ALWAYS AS IDENTITY
        CONSTRAINT docs_digest_pending_pkey PRIMARY KEY,
    deployment_id  UUID,
    system_id      UUID,
    deployment_day DATE,
    attempts        INTEGER NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMP WITH TIME ZONE
);

CREATE INDEX docs_digest_pending_deployment_idx ON docs_digest_pending (deployment_id);

-- The systems and Jira projects indexes, computed in the background by one instance at a time and served from here:
-- computing them costs as much as reading every resource they list. fingerprint is that of the payload and index
-- shape and configuration of the instance that computed them; an instance with another one computes them itself.
-- One row per index, seeded here, so that the refresh only ever updates.
CREATE TABLE docs_index_snapshot
(
    index_name  VARCHAR(40) NOT NULL
        CONSTRAINT docs_index_snapshot_pkey PRIMARY KEY,
    fingerprint VARCHAR(80),
    entity_tag  VARCHAR(80),
    body        BYTEA,
    computed_at TIMESTAMP WITH TIME ZONE
);

INSERT INTO docs_index_snapshot (index_name)
VALUES ('systems'),
       ('jira-projects');
