package com.iflytek.skillhub.governance.catalog;

import com.iflytek.skillhub.domain.governance.CatalogAsset.AssetRef;
import java.time.Instant;
import java.util.Optional;

/** Internal read port for preverified local evidence. Implementations must not fetch content on demand. */
public interface CatalogSourceObservationReader {
    Optional<Observation> find(AssetRef asset, String authorityId, String externalAssetId);

    /** Called in the approval transaction after the graph and asset locks are held. */
    default Optional<Observation> lockObservation(AssetRef asset, String authorityId, String externalAssetId) {
        return find(asset, authorityId, externalAssetId);
    }

    enum Outcome { OBSERVED, UNAVAILABLE }

    record Observation(Outcome outcome, String observedRevision, Instant checkedAt) {}
}
