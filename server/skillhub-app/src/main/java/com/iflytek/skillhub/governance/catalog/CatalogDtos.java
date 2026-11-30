package com.iflytek.skillhub.governance.catalog;

import static com.iflytek.skillhub.domain.governance.CatalogAsset.*;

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
            State state, boolean canDraft, NativeLocation nativeLocation, String externalAssetId) {}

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

    public record VersionRequest(String resolvedVersion, String externalRevision, DescriptorRequest descriptor) {
        @JsonAnySetter
        public void rejectExtra(String key, JsonNode value) {
            throw CatalogException.invalid();
        }
    }

    public record DescriptorRequest(String description) {
        @JsonAnySetter
        public void rejectExtra(String key, JsonNode value) {
            throw CatalogException.invalid();
        }
    }

    public record EditRequest(Long expectedRevision, VersionRequest version) {
        @JsonAnySetter
        public void rejectExtra(String key, JsonNode value) {
            throw CatalogException.invalid();
        }
    }
}
