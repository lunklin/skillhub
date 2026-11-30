-- Namespace delegation authorizes registration. Existing source management additionally
-- requires an explicit assignment. No broad grants are inferred from historical records.
CREATE TABLE governance_source_assignment (
    source_id BIGINT NOT NULL REFERENCES governance_ingest_source(id) ON DELETE CASCADE,
    user_id VARCHAR(128) NOT NULL REFERENCES user_account(id) ON DELETE CASCADE,
    PRIMARY KEY (source_id, user_id)
);

-- Trusted observers provision local observations. Catalog requests only read this table.
CREATE TABLE governance_catalog_observation (
    registry_id VARCHAR(128) NOT NULL,
    asset_type VARCHAR(32) NOT NULL,
    stable_id VARCHAR(128) NOT NULL,
    authority_id VARCHAR(128) NOT NULL,
    external_asset_id VARCHAR(128) NOT NULL,
    outcome VARCHAR(16) NOT NULL CHECK (outcome IN ('OBSERVED', 'UNAVAILABLE')),
    observed_revision VARCHAR(128),
    checked_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (registry_id, asset_type, stable_id),
    FOREIGN KEY (registry_id, asset_type, stable_id)
        REFERENCES governance_asset(registry_id, asset_type, stable_id) ON DELETE CASCADE,
    CHECK ((outcome = 'OBSERVED') = (observed_revision IS NOT NULL))
);
