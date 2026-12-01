package com.iflytek.skillhub.service.governance;

import com.iflytek.skillhub.domain.governance.CatalogAsset;
import com.iflytek.skillhub.domain.governance.ingest.GovernanceIngestVersionAuthority;
import com.iflytek.skillhub.domain.governance.ingest.GovernanceSource;
import com.iflytek.skillhub.domain.governance.ingest.RunEvent;
import com.iflytek.skillhub.governance.catalog.CatalogTrustedVersionReader;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Optional;

@Component
public class CatalogIngestVersionAuthority implements GovernanceIngestVersionAuthority {
    private final JdbcTemplate jdbc;
    private final CatalogTrustedVersionReader catalog;

    public CatalogIngestVersionAuthority(JdbcTemplate jdbc, CatalogTrustedVersionReader catalog) {
        this.jdbc = jdbc;
        this.catalog = catalog;
    }

    @Override
    public Optional<VerifiedVersion> verify(GovernanceSource source, RunEvent.VersionRef versionRef, String resolvedVersion) {
        String reader = jdbc.queryForList("""
                SELECT user_id FROM governance_source_catalog_acl WHERE source_id = ? FOR SHARE
                """, String.class, source.id()).stream().findFirst().orElse(null);
        if (reader == null) {
            return Optional.empty();
        }

        var ref = versionRef.assetRef();
        var type = CatalogAsset.Type.valueOf(ref.assetType().name().toLowerCase(Locale.ROOT));
        var asset = new CatalogAsset.AssetRef(ref.registryId(), type, ref.stableId());
        var version = new CatalogAsset.VersionRef(asset, versionRef.immutableVersionId());
        return catalog.verifyForIntake(version, source.namespace(), resolvedVersion, reader).map(verified -> new VerifiedVersion(
                versionRef, verified.namespace(), verified.resolvedVersion(),
                verified.snapshot().packageFingerprint(), verified.snapshot().externalRevision(),
                verified.snapshot().complianceSnapshotDigest()));
    }
}
