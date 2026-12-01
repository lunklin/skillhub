-- Keep the original description column readable by W2 and add structured fields only for new writes.
ALTER TABLE governance_asset_version ADD COLUMN descriptor_definition JSONB;

CREATE TABLE governance_asset_version_edge (
    registry_id VARCHAR(128) NOT NULL,
    from_type VARCHAR(32) NOT NULL,
    from_id VARCHAR(128) NOT NULL,
    from_version_id VARCHAR(128) NOT NULL,
    position INTEGER NOT NULL CHECK (position >= 0),
    to_type VARCHAR(32) NOT NULL,
    to_id VARCHAR(128) NOT NULL,
    to_version_id VARCHAR(128) NOT NULL,
    kind VARCHAR(32) NOT NULL,
    required BOOLEAN NOT NULL,
    role VARCHAR(128) NOT NULL,
    step_id VARCHAR(128),
    display_snapshot VARCHAR(256),
    PRIMARY KEY (registry_id, from_type, from_id, from_version_id, position),
    FOREIGN KEY (registry_id, from_type, from_id, from_version_id)
        REFERENCES governance_asset_version(registry_id, asset_type, stable_id, immutable_version_id)
        ON DELETE CASCADE
);

-- Both native and governed targets use fixed IDs. An edge survives target removal, but is
-- withheld from reads whenever the target's current ACL cannot be confirmed.
CREATE INDEX governance_asset_version_edge_target ON governance_asset_version_edge
    (registry_id, to_type, to_id, to_version_id);
