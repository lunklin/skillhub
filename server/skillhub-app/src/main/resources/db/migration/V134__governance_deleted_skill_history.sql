-- Keep the exact identities already referenced by governance history. No package,
-- manifest, file metadata or ACL snapshot survives in this projection.
CREATE TABLE governance_deleted_skill_version (
    version_id BIGINT PRIMARY KEY,
    skill_id BIGINT NOT NULL,
    namespace_id BIGINT NOT NULL REFERENCES namespace(id) ON DELETE CASCADE,
    resolved_version VARCHAR(64) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX governance_deleted_skill_version_skill_idx ON governance_deleted_skill_version(skill_id);

-- Suite member foreign keys are cleared by native deletion. Preserve just the
-- immutable join for previously published Suite versions.
CREATE TABLE governance_deleted_suite_member (
    member_id BIGINT PRIMARY KEY REFERENCES skill_suite_version_member(id) ON DELETE CASCADE,
    version_id BIGINT NOT NULL REFERENCES governance_deleted_skill_version(version_id) ON DELETE CASCADE
);

CREATE INDEX governance_deleted_suite_member_version_idx ON governance_deleted_suite_member(version_id);
CREATE INDEX governance_skill_edge_history_idx
    ON governance_asset_version_edge(to_id, to_version_id) WHERE to_type = 'skill';
CREATE INDEX governance_skill_run_history_idx
    ON governance_run_projection(stable_id, immutable_version_id) WHERE asset_type = 'SKILL';

CREATE FUNCTION governance_retain_deleted_skill_version() RETURNS TRIGGER
LANGUAGE plpgsql AS $$
BEGIN
    INSERT INTO governance_deleted_skill_version(version_id, skill_id, namespace_id, resolved_version, created_at)
    SELECT OLD.id, s.id, s.namespace_id, OLD.version, OLD.created_at
    FROM skill s
    WHERE s.id = OLD.skill_id AND (
        EXISTS (
            SELECT 1 FROM governance_asset_version_edge e
            JOIN governance_asset_version v ON
                (v.registry_id, v.asset_type, v.stable_id, v.immutable_version_id) =
                (e.registry_id, e.from_type, e.from_id, e.from_version_id)
            WHERE e.to_type = 'skill' AND e.to_id = CAST(s.id AS varchar)
              AND e.to_version_id = CAST(OLD.id AS varchar)
              AND v.governance_state IN ('approved', 'disabled', 'archived')
        ) OR EXISTS (
            SELECT 1 FROM governance_run_projection p
            JOIN governance_ingest_source src ON src.id = p.source_id
            WHERE p.asset_type = 'SKILL' AND p.stable_id = CAST(s.id AS varchar)
              AND p.immutable_version_id = CAST(OLD.id AS varchar) AND src.namespace_id = s.namespace_id
        ) OR EXISTS (
            SELECT 1 FROM skill_suite_version_member m JOIN skill_suite_version v ON v.id = m.suite_version_id
            WHERE m.skill_id = s.id AND m.skill_version_id = OLD.id AND v.status IN ('PUBLISHED', 'YANKED')
        )
    );

    INSERT INTO governance_deleted_suite_member(member_id, version_id)
    SELECT m.id, OLD.id
    FROM skill_suite_version_member m JOIN skill_suite_version v ON v.id = m.suite_version_id
    JOIN governance_deleted_skill_version h ON h.version_id = m.skill_version_id
    WHERE m.skill_id = OLD.skill_id AND m.skill_version_id = OLD.id AND v.status IN ('PUBLISHED', 'YANKED');
    RETURN OLD;
END;
$$;

-- A database trigger also covers native delete paths using the previous app
-- image during a rolling upgrade. The history commits with the original delete.
CREATE TRIGGER governance_retain_deleted_skill_version
    BEFORE DELETE ON skill_version FOR EACH ROW EXECUTE FUNCTION governance_retain_deleted_skill_version();
