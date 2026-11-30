package com.iflytek.skillhub.governance.catalog;

import static com.iflytek.skillhub.domain.governance.CatalogAsset.*;
import static com.iflytek.skillhub.domain.governance.CatalogVersionRelations.*;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;

public final class CatalogDtos {
    private CatalogDtos() {}

    public record Asset(
            AssetRef assetRef, String namespace, String name, String businessCategory,
            String creatorId, List<String> maintainerIds, String ownerId, Risk risk, String visibility,
            SourceMode sourceMode, String authorityId, VersionRef approvedVersionRef, SourceHealth sourceHealth,
            State state, boolean canDraft, boolean canReview, NativeLocation nativeLocation, String externalAssetId) {}

    public record NativeLocation(String slug, String version) {}
    public record Page<T>(List<T> items, long total, int page, int size) {}
    public record Summary(long total, Map<String, Long> byType, Map<String, Long> byState,
                          Map<String, Long> byOwner, long ownerUnassigned, Long pendingDependencies) {}
    public record Capabilities(String registryId, List<String> draftNamespaces, List<String> externalAuthorities) {}
    public record DraftResult(Asset asset, Draft version) {}

    public record Filters(String q, Type assetType, String namespace, String ownerId,
                          String businessCategory, State state, SourceMode sourceMode) {}

    public record RegisterRequest(Type assetType, String namespace, String name, String businessCategory,
                                  Risk risk, Visibility visibility, SourceMode sourceMode, String authorityId,
                                  String externalAssetId, VersionRequest version) {
        @JsonAnySetter
        public void rejectExtra(String key, JsonNode value) {
            throw CatalogException.invalid();
        }
    }

    public record VersionRequest(String resolvedVersion, String externalRevision, DescriptorRequest descriptor,
                                 List<EdgeRequest> edges) {
        public VersionRequest(String resolvedVersion, String externalRevision, DescriptorRequest descriptor) {
            this(resolvedVersion, externalRevision, descriptor, null);
        }

        @JsonAnySetter
        public void rejectExtra(String key, JsonNode value) {
            throw CatalogException.invalid();
        }
    }

    public record DescriptorRequest(String description, Workflow workflow, Contract contract) {
        public DescriptorRequest(String description) {
            this(description, null, null);
        }

        @JsonAnySetter
        public void rejectExtra(String key, JsonNode value) {
            throw CatalogException.invalid();
        }
    }

    public record EdgeRequest(VersionRef to, Kind kind, Boolean required, String role,
                              String stepId, String displaySnapshot) {
        @JsonAnySetter
        public void rejectExtra(String key, JsonNode value) {
            throw CatalogException.invalid();
        }
    }

    public record SubmitRequest(Long expectedRevision) {
        @JsonAnySetter
        public void rejectExtra(String key, JsonNode value) {
            throw CatalogException.invalid();
        }
    }

    public record ReviewRequest(Long expectedRevision, Decision decision) {
        @JsonAnySetter
        public void rejectExtra(String key, JsonNode value) {
            throw CatalogException.invalid();
        }
    }

    public record ReviewResult(Draft version, VersionRef approvedVersionRef) {}
    public record VersionDiff(Draft before, Draft after, List<Edge> addedEdges, List<Edge> removedEdges) {}
    public record RelatedVersion(VersionRef versionRef, String resolvedVersion, String namespace,
                                 String name, String ownerId, int depth, List<Edge> edges) {}
    public record RelationPage(List<RelatedVersion> items, long total, int page, int size,
                               boolean truncated, String notice) {}

    public record EditRequest(Long expectedRevision, VersionRequest version) {
        @JsonAnySetter
        public void rejectExtra(String key, JsonNode value) {
            throw CatalogException.invalid();
        }
    }
}
