package com.iflytek.skillhub.governance.catalog;

import com.iflytek.skillhub.domain.governance.CatalogAsset.AssetRef;
import java.time.Instant;
import java.util.Optional;

/** Internal read port for preverified local evidence. Implementations must not fetch content on demand. */
public interface CatalogSourceObservationReader {
    Optional<Observation> find(AssetRef asset, String authorityId, String externalAssetId);

    enum Outcome { OBSERVED, UNAVAILABLE }

    record Observation(Outcome outcome, String observedRevision, Instant checkedAt) {}
}
