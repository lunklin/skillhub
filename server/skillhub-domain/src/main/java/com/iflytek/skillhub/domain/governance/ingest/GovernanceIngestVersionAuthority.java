package com.iflytek.skillhub.domain.governance.ingest;

import java.util.Optional;

/** Catalog port invoked inside the source-locked receipt transaction. */
@FunctionalInterface
public interface GovernanceIngestVersionAuthority {
    /**
     * Resolve only the requested exact version if the authenticated source is currently authorized
     * to report it. Check the authoritative ACL and reportability at an appropriate consistency
     * point within this same transaction. Missing, hidden and no-longer-reportable all return empty.
     * The source's own version allowlist is checked independently by the receiver.
     */
    Optional<VerifiedVersion> verify(GovernanceSource source, RunEvent.VersionRef versionRef, String resolvedVersion);

    record VerifiedVersion(RunEvent.VersionRef versionRef, String namespace, String resolvedVersion,
                           String packageFingerprint, String externalRevision, String complianceSnapshotDigest) {
        public boolean matches(RunEvent event) {
            return versionRef.equals(event.versionRef()) && namespace.equals(event.namespace())
                    && resolvedVersion.equals(event.resolvedVersion())
                    && agrees(event.packageFingerprint(), packageFingerprint)
                    && agrees(event.externalRevision(), externalRevision)
                    && agrees(event.complianceSnapshotDigest(), complianceSnapshotDigest);
        }

        private static boolean agrees(String claimed, String authoritative) {
            return claimed == null || claimed.equals(authoritative);
        }
    }
}
