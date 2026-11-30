package com.iflytek.skillhub.domain.governance;

import static com.iflytek.skillhub.domain.governance.CatalogVersionRelations.*;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Stable identifiers and version data shared by the catalog and trusted readers. */
public final class CatalogAsset {
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:+-]{0,127}");

    private CatalogAsset() {}

    public enum Type { skill, suite, workflow, agent, tool, contract, prompt_rules, knowledge }
    public enum SourceMode { native_registry, descriptor, external }
    public enum State { ungoverned, draft, pending, approved, disabled, archived }
    public enum Risk { low, medium, high }
    public enum Visibility { PRIVATE, NAMESPACE_ONLY }
    public enum HealthState { healthy, unavailable, drifted, unverified }

    public record AssetRef(String registryId, Type assetType, String stableId) implements StrictDefinition {}
    public record VersionRef(AssetRef assetRef, String immutableVersionId) implements StrictDefinition {}
    public record SourceSnapshot(String externalRevision, String packageFingerprint, String complianceSnapshotDigest) {}
    public record SourceHealth(HealthState state, String observedRevision, Instant checkedAt) {
        public static SourceHealth unverified() {
            return new SourceHealth(HealthState.unverified, null, null);
        }
    }

    public record Descriptor(String description, Workflow workflow, Contract contract) {
        public Descriptor(String description) {
            this(description, null, null);
        }
    }
    public record DraftContent(String resolvedVersion, String externalRevision, Descriptor descriptor) {}
    public record Registration(long namespaceId, String creatorId, AssetRef assetRef, String name,
                               String businessCategory, Risk risk, Visibility visibility,
                               SourceMode sourceMode, String authorityId, String externalAssetId) {}
    public record Draft(VersionRef versionRef, String resolvedVersion, State governanceState, String nativeState,
                        SourceSnapshot sourceSnapshot, List<String> testEvidenceRefs, Descriptor descriptor,
                        Long revision, Instant createdAt, List<Edge> edges) {
        public Draft withDetails(SourceSnapshot snapshot, List<Edge> visibleEdges) {
            return new Draft(versionRef, resolvedVersion, governanceState, nativeState, snapshot,
                    testEvidenceRefs, descriptor, revision, createdAt, visibleEdges);
        }
    }

    public static boolean validId(String value) {
        return value != null && ID.matcher(value).matches();
    }

    public static boolean fixedId(String value) {
        return validId(value) && !List.of("latest", "head", "main", "master", "stable", "current", "default", "next")
                .contains(value.toLowerCase(Locale.ROOT));
    }
}
