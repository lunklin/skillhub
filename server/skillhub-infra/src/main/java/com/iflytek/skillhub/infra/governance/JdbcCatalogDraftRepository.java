package com.iflytek.skillhub.infra.governance;

import static com.iflytek.skillhub.domain.governance.CatalogAsset.*;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.iflytek.skillhub.domain.governance.CatalogDraftRepository;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Database constraints arbitrate duplicate drafts and competing edits in the application transaction. */
@Repository
public class JdbcCatalogDraftRepository implements CatalogDraftRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public JdbcCatalogDraftRepository(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    @Override
    public boolean insertAsset(Registration input) {
        AssetRef ref = input.assetRef();
        return jdbc.update("""
                INSERT INTO governance_asset
                  (registry_id, asset_type, stable_id, namespace_id, creator_id, owner_id,
                   name, business_category, risk, visibility, source_mode, authority_id, external_asset_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT DO NOTHING
                """, ref.registryId(), ref.assetType().name(), ref.stableId(), input.namespaceId(),
                input.creatorId(), input.creatorId(), input.name(), input.businessCategory(),
                input.risk().name(), input.visibility().name(), input.sourceMode().name(),
                input.authorityId(), input.externalAssetId()) == 1;
    }

    @Override
    public boolean insertVersion(VersionRef version, DraftContent content, String actorId) {
        AssetRef ref = version.assetRef();
        return jdbc.update("""
                INSERT INTO governance_asset_version
                  (registry_id, asset_type, stable_id, immutable_version_id, resolved_version,
                   external_revision, descriptor_description, descriptor_definition, creator_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, CAST(? AS jsonb), ?)
                ON CONFLICT DO NOTHING
                """, ref.registryId(), ref.assetType().name(), ref.stableId(), version.immutableVersionId(),
                content.resolvedVersion(), content.externalRevision(), description(content), definition(content), actorId) == 1;
    }

    @Override
    public boolean updateVersion(VersionRef version, DraftContent content, long expectedRevision) {
        AssetRef ref = version.assetRef();
        return jdbc.update("""
                UPDATE governance_asset_version
                SET resolved_version = ?, external_revision = ?, descriptor_description = ?,
                    descriptor_definition = CAST(? AS jsonb), revision = revision + 1
                WHERE registry_id = ? AND asset_type = ? AND stable_id = ? AND immutable_version_id = ?
                  AND governance_state = 'draft' AND revision = ?
                """, content.resolvedVersion(), content.externalRevision(), description(content), definition(content),
                ref.registryId(), ref.assetType().name(), ref.stableId(), version.immutableVersionId(),
                expectedRevision) == 1;
    }

    private String definition(DraftContent content) {
        Descriptor descriptor = content.descriptor();
        if (descriptor == null || (descriptor.workflow() == null && descriptor.contract() == null)) {
            return null;
        }
        try {
            return mapper.writeValueAsString(descriptor.workflow() == null
                    ? Map.of("contract", descriptor.contract()) : Map.of("workflow", descriptor.workflow()));
        } catch (JsonProcessingException invalid) {
            throw new IllegalStateException("Cannot store catalog descriptor", invalid);
        }
    }

    private String description(DraftContent content) {
        return content.descriptor() == null ? null : content.descriptor().description();
    }
}
