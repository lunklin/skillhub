-- The enterprise authorization owner provisions a distinct catalog identity for each approved source.
-- A source operator cannot grant catalog access through the source management endpoints.
CREATE TABLE governance_source_catalog_acl (
    source_id BIGINT PRIMARY KEY REFERENCES governance_ingest_source(id) ON DELETE CASCADE,
    user_id VARCHAR(128) NOT NULL REFERENCES user_account(id) ON DELETE CASCADE
);
