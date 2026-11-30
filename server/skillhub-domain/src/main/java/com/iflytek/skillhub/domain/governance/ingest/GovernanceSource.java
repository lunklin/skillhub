package com.iflytek.skillhub.domain.governance.ingest;

import java.time.Instant;
import java.util.List;

import static com.iflytek.skillhub.domain.governance.ingest.GovernanceFailure.Reason.*;

public record GovernanceSource(
        long id, String sourceId, String registryId, long namespaceId, String namespace, boolean namespaceActive,
        boolean enabled, Classification classification, RunEvent.Evidence maxEvidence, boolean supportsPause,
        List<RunEvent.VersionRef> versions) {

    public enum Classification { L0, L1 }

    public void requireEnabled() {
        if (!enabled || classification != Classification.L1 || !namespaceActive) {
            throw SOURCE_DISABLED.failure();
        }
    }

    public void authorize(RunEvent event) {
        if (!registryId.equals(event.versionRef().assetRef().registryId())
                || !namespace.equals(event.namespace()) || !versions.contains(event.versionRef())) {
            throw RESOURCE_UNAVAILABLE.failure();
        }
        if (!maxEvidence.permits(event.evidence())
                || (!supportsPause && (event.eventType() == RunEvent.Type.PAUSED || event.eventType() == RunEvent.Type.RESUMED))) {
            throw FORBIDDEN.failure();
        }
    }

    public record Credential(long sourceKey, String credentialId, Instant expiresAt, Instant revokedAt) {
        public boolean validAt(Instant now) {
            return revokedAt == null && now.isBefore(expiresAt);
        }
    }
}
