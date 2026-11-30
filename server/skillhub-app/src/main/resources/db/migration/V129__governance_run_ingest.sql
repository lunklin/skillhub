-- Grants are provisioned by the enterprise authorization owner. Source operators cannot edit them.
CREATE TABLE governance_source_operator (
    registry_id VARCHAR(128) NOT NULL,
    namespace_id BIGINT NOT NULL REFERENCES namespace(id) ON DELETE CASCADE,
    user_id VARCHAR(128) NOT NULL REFERENCES user_account(id) ON DELETE CASCADE,
    l1_allowed BOOLEAN NOT NULL DEFAULT FALSE,
    max_evidence VARCHAR(32) NOT NULL,
    supports_pause BOOLEAN NOT NULL DEFAULT FALSE,
    PRIMARY KEY (registry_id, namespace_id, user_id)
);

CREATE TABLE governance_ingest_source (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    source_id VARCHAR(128) NOT NULL,
    registry_id VARCHAR(128) NOT NULL,
    -- A historical binding survives native namespace deletion without blocking that operation.
    namespace_id BIGINT NOT NULL,
    registered_namespace VARCHAR(128) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT FALSE,
    classification VARCHAR(2) NOT NULL CHECK (classification IN ('L0', 'L1')),
    max_evidence VARCHAR(32) NOT NULL,
    supports_pause BOOLEAN NOT NULL,
    allowed_versions JSONB NOT NULL CHECK (jsonb_typeof(allowed_versions) = 'array'),
    UNIQUE (registry_id, source_id),
    CHECK (NOT enabled OR classification = 'L1')
);
CREATE INDEX governance_ingest_source_namespace_idx ON governance_ingest_source (registry_id, namespace_id, source_id);

CREATE TABLE governance_ingest_credential (
    credential_id UUID PRIMARY KEY,
    source_id BIGINT NOT NULL REFERENCES governance_ingest_source(id),
    token_hash CHAR(64) NOT NULL UNIQUE,
    expires_at TIMESTAMPTZ NOT NULL,
    revoked_at TIMESTAMPTZ
);
CREATE UNIQUE INDEX governance_ingest_credential_active_idx
    ON governance_ingest_credential (source_id) WHERE revoked_at IS NULL;

CREATE TABLE governance_ingest_rate (
    source_id BIGINT PRIMARY KEY REFERENCES governance_ingest_source(id),
    window_start TIMESTAMPTZ NOT NULL,
    used INT NOT NULL
);

-- The validated v1 event and receipt are committed together. The event JSON represents the
-- canonical fields, never the original request body. The source identity is server-derived.
CREATE TABLE governance_run_event (
    source_id BIGINT NOT NULL REFERENCES governance_ingest_source(id),
    event_id VARCHAR(128) NOT NULL,
    run_id VARCHAR(128) NOT NULL,
    sequence BIGINT NOT NULL CHECK (sequence > 0),
    receipt_id UUID NOT NULL UNIQUE,
    received_at TIMESTAMPTZ NOT NULL,
    content_hash CHAR(64) NOT NULL,
    actor_kind VARCHAR(8) NOT NULL CHECK (actor_kind IN ('person', 'service')),
    actor_id VARCHAR(128) NOT NULL,
    classification VARCHAR(2) NOT NULL CHECK (classification = 'L1'),
    request_id VARCHAR(64),
    event JSONB NOT NULL,
    PRIMARY KEY (source_id, event_id),
    UNIQUE (source_id, run_id, sequence)
);
CREATE INDEX governance_run_event_received_idx ON governance_run_event (source_id, received_at DESC);

CREATE TABLE governance_run_projection (
    source_id BIGINT NOT NULL REFERENCES governance_ingest_source(id),
    run_id VARCHAR(128) NOT NULL,
    namespace VARCHAR(128) NOT NULL,
    root_run_id VARCHAR(128),
    parent_run_id VARCHAR(128),
    asset_type VARCHAR(32) NOT NULL,
    stable_id VARCHAR(128) NOT NULL,
    immutable_version_id VARCHAR(128) NOT NULL,
    actor_kind VARCHAR(8) NOT NULL CHECK (actor_kind IN ('person', 'service')),
    actor_id VARCHAR(128) NOT NULL,
    first_received_at TIMESTAMPTZ NOT NULL,
    started_at TIMESTAMPTZ,
    last_observed_at TIMESTAMPTZ,
    local_state VARCHAR(32) NOT NULL,
    evidence VARCHAR(32) NOT NULL,
    PRIMARY KEY (source_id, run_id),
    CHECK ((root_run_id IS NULL) = (parent_run_id IS NULL))
);
CREATE INDEX governance_run_projection_parent_idx
    ON governance_run_projection (source_id, parent_run_id) WHERE parent_run_id IS NOT NULL;

-- Projection starts only at real root rows. Disconnected, inconsistent, over-depth and cyclic
-- components cannot confer a root or child count. Late ancestors take effect without child writes.
CREATE FUNCTION governance_run_reconciled(
    requested_source_id BIGINT, incomplete_before TIMESTAMPTZ DEFAULT '-infinity'
)
RETURNS TABLE (
    run_id VARCHAR, relationship_verified BOOLEAN, state VARCHAR, last_observed_at TIMESTAMPTZ,
    work_eligible BOOLEAN, asset_run_eligible BOOLEAN
)
LANGUAGE SQL STABLE AS $$
WITH RECURSIVE verified AS (
    SELECT source_id, run_id, namespace, actor_kind, actor_id, run_id AS root_id, 0 AS depth
    FROM governance_run_projection
    WHERE source_id = requested_source_id AND parent_run_id IS NULL
    UNION ALL
    SELECT child.source_id, child.run_id, child.namespace, child.actor_kind, child.actor_id, parent.root_id, parent.depth + 1
    FROM verified parent
    JOIN governance_run_projection child ON child.source_id = parent.source_id
        AND child.namespace = parent.namespace
        AND child.actor_kind = parent.actor_kind AND child.actor_id = parent.actor_id
        AND child.parent_run_id = parent.run_id AND child.root_run_id = parent.root_id
    WHERE parent.depth < 64
)
SELECT run.run_id, verified.run_id IS NOT NULL AS relationship_verified,
    CASE
        WHEN verified.run_id IS NULL THEN 'PENDING_RECONCILIATION'
        WHEN run.local_state IN ('RUNNING', 'PAUSED') AND run.last_observed_at <= incomplete_before THEN 'INCOMPLETE'
        ELSE run.local_state
    END AS state,
    run.last_observed_at,
    verified.run_id IS NOT NULL AND run.root_run_id IS NULL AND run.started_at IS NOT NULL,
    verified.run_id IS NOT NULL AND run.started_at IS NOT NULL
FROM governance_run_projection run
LEFT JOIN verified USING (source_id, run_id)
WHERE run.source_id = requested_source_id
$$;

-- One row per authenticated source and closed-vocabulary reason. Source key zero aggregates
-- failures without verified source attribution. No submitted IDs or payload are kept here.
CREATE TABLE governance_ingest_quality (
    source_id BIGINT NOT NULL,
    category VARCHAR(32) NOT NULL,
    total BIGINT NOT NULL CHECK (total > 0),
    PRIMARY KEY (source_id, category)
);
