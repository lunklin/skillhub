package com.iflytek.skillhub.governance.catalog;

import com.iflytek.skillhub.domain.governance.CatalogAsset.VersionRef;

import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Exact historical version ACL for Run and L2 reads, using the current catalog authority. */
@Component
public class RunTargetVersionReader {
    private final CatalogQueryRepository query;
    private final boolean catalogEnabled;
    private final String registry;

    public RunTargetVersionReader(CatalogQueryRepository query,
                                  @Value("${skillhub.governance.catalog.enabled:false}") boolean catalogEnabled,
                                  @Value("${skillhub.governance.registry-id:}") String registry) {
        this.query = query;
        this.catalogEnabled = catalogEnabled;
        this.registry = registry;
    }

    public Optional<VisibleVersion> find(VersionRef ref, String actor) {
        if (!catalogEnabled || !registry.equals(ref.assetRef().registryId())) {
            return Optional.empty();
        }
        return query.asset(ref.assetRef(), actor)
                .flatMap(asset -> query.version(asset, actor, ref.immutableVersionId())
                        .map(version -> new VisibleVersion(asset.namespace(), version.resolvedVersion(),
                                CatalogQueryRepository.DELETED.equals(version.nativeState()))))
                .or(() -> query.deletedSkillVersion(ref, actor)
                        .map(history -> new VisibleVersion(history.namespace(), history.version().resolvedVersion(), true)));
    }

    public record VisibleVersion(String namespace, String resolvedVersion, boolean deleted) {}
}
