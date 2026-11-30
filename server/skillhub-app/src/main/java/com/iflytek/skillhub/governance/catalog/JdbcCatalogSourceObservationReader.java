package com.iflytek.skillhub.governance.catalog;

import com.iflytek.skillhub.domain.governance.CatalogAsset.AssetRef;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.Optional;

/** Reads the last trusted local observation associated with an external authority and asset. */
@Repository
class JdbcCatalogSourceObservationReader implements CatalogSourceObservationReader {
    private final JdbcTemplate jdbc;

    JdbcCatalogSourceObservationReader(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Observation> find(AssetRef asset, String authorityId, String externalAssetId) {
        return find(asset, authorityId, externalAssetId, false);
    }

    @Override
    public Optional<Observation> lockObservation(AssetRef asset, String authorityId, String externalAssetId) {
        return find(asset, authorityId, externalAssetId, true);
    }

    private Optional<Observation> find(AssetRef asset, String authorityId, String externalAssetId, boolean lock) {
        var observations = jdbc.query("""
                SELECT outcome, observed_revision, checked_at FROM governance_catalog_observation
                WHERE registry_id = ? AND asset_type = ? AND stable_id = ?
                  AND authority_id = ? AND external_asset_id = ?
                """ + (lock ? " FOR SHARE" : ""), (rs, index) -> new Observation(Outcome.valueOf(rs.getString("outcome")),
                rs.getString("observed_revision"), rs.getObject("checked_at", OffsetDateTime.class).toInstant()),
                asset.registryId(), asset.assetType().name(), asset.stableId(), authorityId, externalAssetId);
        return observations.stream().findFirst();
    }
}
