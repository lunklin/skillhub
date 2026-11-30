-- Native Skill and Suite rows remain authoritative and are projected by typed primary key.
CREATE TABLE governance_asset (
    registry_id VARCHAR(128) NOT NULL,
    asset_type VARCHAR(32) NOT NULL,
    stable_id VARCHAR(128) NOT NULL,
    namespace_id BIGINT NOT NULL REFERENCES namespace(id),
    name VARCHAR(256) NOT NULL,
    business_category VARCHAR(128),
    creator_id VARCHAR(128) NOT NULL REFERENCES user_account(id),
    owner_id VARCHAR(128) REFERENCES user_account(id),
    risk VARCHAR(16) NOT NULL CHECK (risk IN ('low','medium','high')),
    visibility VARCHAR(32) NOT NULL CHECK (visibility IN ('PRIVATE','NAMESPACE_ONLY')),
    source_mode VARCHAR(32) NOT NULL,
    authority_id VARCHAR(128) NOT NULL,
    external_asset_id VARCHAR(128),
    approved_version_id VARCHAR(128),
    PRIMARY KEY (registry_id, asset_type, stable_id),
    CONSTRAINT governance_asset_type CHECK (asset_type IN
        ('skill','suite','workflow','agent','tool','contract','prompt_rules','knowledge')),
    CONSTRAINT governance_asset_authority CHECK (
        (source_mode = 'external' AND external_asset_id IS NOT NULL)
        OR (source_mode = 'descriptor' AND external_asset_id IS NULL
            AND asset_type NOT IN ('skill','suite','knowledge') AND authority_id = registry_id)
    ),
    UNIQUE (registry_id, asset_type, authority_id, external_asset_id)
);

CREATE INDEX governance_asset_namespace ON governance_asset(namespace_id);

CREATE TABLE governance_asset_version (
    registry_id VARCHAR(128) NOT NULL,
    asset_type VARCHAR(32) NOT NULL,
    stable_id VARCHAR(128) NOT NULL,
    immutable_version_id VARCHAR(128) NOT NULL,
    resolved_version VARCHAR(128) NOT NULL,
    governance_state VARCHAR(16) NOT NULL DEFAULT 'draft'
        CHECK (governance_state IN ('draft','pending','approved','disabled','archived')),
    external_revision VARCHAR(128),
    descriptor_description VARCHAR(2048),
    revision BIGINT NOT NULL DEFAULT 1 CHECK (revision > 0),
    creator_id VARCHAR(128) NOT NULL REFERENCES user_account(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (registry_id, asset_type, stable_id, immutable_version_id),
    FOREIGN KEY (registry_id, asset_type, stable_id)
        REFERENCES governance_asset(registry_id, asset_type, stable_id),
    CHECK ((external_revision IS NULL) <> (descriptor_description IS NULL)),
    UNIQUE (registry_id, asset_type, stable_id, resolved_version),
    UNIQUE (registry_id, asset_type, stable_id, external_revision)
);

ALTER TABLE governance_asset ADD CONSTRAINT governance_approved_version
    FOREIGN KEY (registry_id, asset_type, stable_id, approved_version_id)
    REFERENCES governance_asset_version(registry_id, asset_type, stable_id, immutable_version_id);

CREATE INDEX governance_asset_version_order ON governance_asset_version
    (registry_id, asset_type, stable_id, created_at DESC, immutable_version_id);
