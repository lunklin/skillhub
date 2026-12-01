-- Grants and L2 policy are provisioned explicitly by the authorization owner.
-- Registry roles and source assignments never populate these tables.
CREATE TABLE governance_run_read_grant (
    registry_id VARCHAR(128) NOT NULL,
    namespace_id BIGINT NOT NULL REFERENCES namespace(id) ON DELETE CASCADE,
    user_id VARCHAR(128) NOT NULL REFERENCES user_account(id) ON DELETE CASCADE,
    access VARCHAR(12) NOT NULL CHECK (access IN ('OWN', 'DETAIL', 'AGGREGATE')),
    PRIMARY KEY (registry_id, user_id, namespace_id)
);

CREATE TABLE governance_feedback_grant (
    registry_id VARCHAR(128) NOT NULL,
    namespace_id BIGINT NOT NULL REFERENCES namespace(id) ON DELETE CASCADE,
    user_id VARCHAR(128) NOT NULL REFERENCES user_account(id) ON DELETE CASCADE,
    can_submit BOOLEAN NOT NULL DEFAULT FALSE,
    can_handle BOOLEAN NOT NULL DEFAULT FALSE,
    PRIMARY KEY (registry_id, namespace_id, user_id)
);

CREATE TABLE governance_feedback_policy (
    registry_id VARCHAR(128) NOT NULL,
    namespace_id BIGINT NOT NULL REFERENCES namespace(id) ON DELETE CASCADE,
    classification VARCHAR(2) NOT NULL CHECK (classification = 'L2'),
    default_assignee_id VARCHAR(128) NOT NULL REFERENCES user_account(id) ON DELETE CASCADE,
    PRIMARY KEY (registry_id, namespace_id)
);

-- Pilot L2 accepts only exact, pre-reviewed summaries bound to a category. An empty
-- allowlist closes submission. The API cannot provision or edit policy.
CREATE TABLE governance_feedback_summary_policy (
    registry_id VARCHAR(128) NOT NULL,
    namespace_id BIGINT NOT NULL,
    category VARCHAR(16) NOT NULL CHECK (category IN ('issue', 'suggestion', 'rating')),
    summary VARCHAR(240) NOT NULL CHECK (length(summary) BETWEEN 1 AND 240),
    PRIMARY KEY (registry_id, namespace_id, category, summary),
    FOREIGN KEY (registry_id, namespace_id) REFERENCES governance_feedback_policy(registry_id, namespace_id)
        ON DELETE CASCADE
);

CREATE TABLE governance_feedback (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    registry_id VARCHAR(128) NOT NULL,
    namespace_id BIGINT NOT NULL,
    -- A Run target stores its exact accepted version as an anchor for future reauthorization.
    source_id VARCHAR(128),
    run_id VARCHAR(128),
    asset_type VARCHAR(32) NOT NULL,
    stable_id VARCHAR(128) NOT NULL,
    immutable_version_id VARCHAR(128) NOT NULL,
    author_id VARCHAR(128) NOT NULL,
    assignee_id VARCHAR(128) NOT NULL,
    category VARCHAR(16) NOT NULL CHECK (category IN ('issue', 'suggestion', 'rating')),
    rating SMALLINT CHECK (rating BETWEEN 1 AND 5),
    summary VARCHAR(240) NOT NULL CHECK (length(summary) BETWEEN 1 AND 240),
    status VARCHAR(16) NOT NULL CHECK (status IN ('open', 'in_progress', 'resolved')),
    revision BIGINT NOT NULL DEFAULT 1 CHECK (revision >= 1),
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    CHECK ((source_id IS NULL) = (run_id IS NULL))
);

CREATE INDEX governance_feedback_run_idx ON governance_feedback (registry_id, source_id, run_id, id DESC)
    WHERE run_id IS NOT NULL;
CREATE INDEX governance_feedback_version_idx ON governance_feedback
    (registry_id, asset_type, stable_id, immutable_version_id, id DESC) WHERE run_id IS NULL;
