package com.iflytek.skillhub.governance.catalog;

import static com.iflytek.skillhub.domain.governance.CatalogAsset.*;
import static com.iflytek.skillhub.governance.catalog.CatalogDtos.*;

import com.iflytek.skillhub.auth.rbac.PlatformPrincipal;
import com.iflytek.skillhub.domain.audit.AuditDetail;
import com.iflytek.skillhub.domain.audit.AuditLogService;
import com.iflytek.skillhub.domain.governance.CatalogDraftRepository;
import com.iflytek.skillhub.domain.user.UserAccountRepository;
import com.iflytek.skillhub.observability.RequestIdAccessor;
import java.time.Clock;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CatalogService {
    public static final String READ = "governance:asset:read";
    public static final String DRAFT = "governance:asset:draft";

    private final CatalogQueryRepository query;
    private final CatalogDraftRepository drafts;
    private final CatalogNativeSkillSnapshot skillSnapshots;
    private final AuditLogService audit;
    private final RequestIdAccessor requestId;
    private final ObjectProvider<CatalogSourceObservationReader> observations;
    private final Clock clock;
    private final UserAccountRepository users;
    private final boolean enabled;
    private final String registry;
    private final List<String> externalAuthorities;

    public CatalogService(CatalogQueryRepository query, CatalogDraftRepository drafts, CatalogNativeSkillSnapshot skillSnapshots,
                          AuditLogService audit,
                          RequestIdAccessor requestId, ObjectProvider<CatalogSourceObservationReader> observations,
                          Clock clock, UserAccountRepository users,
                          @Value("${skillhub.governance.catalog.enabled:false}") boolean enabled,
                          @Value("${skillhub.governance.registry-id:}") String registry,
                          @Value("${skillhub.governance.catalog.external-authorities:}") String externalAuthorities) {
        this.query = query;
        this.drafts = drafts;
        this.skillSnapshots = skillSnapshots;
        this.audit = audit;
        this.requestId = requestId;
        this.observations = observations;
        this.clock = clock;
        this.users = users;
        this.enabled = enabled;
        this.registry = registry;
        this.externalAuthorities = Arrays.stream(externalAuthorities.split(",")).map(String::trim)
                .filter(id -> validId(id) && !id.equals(registry)).distinct().sorted().toList();
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Page<Asset> list(PlatformPrincipal principal, Filters filters, int page, int size) {
        String actor = actor(principal, READ);
        validateFilters(filters);
        var result = query.list(registry, actor, filters, page, size);
        return new Page<>(result.items().stream().map(asset -> project(asset, principal)).toList(),
                result.total(), result.page(), result.size());
    }

    @Transactional(readOnly = true)
    public Summary summary(PlatformPrincipal principal, Filters filters) {
        String actor = actor(principal, READ);
        validateFilters(filters);
        return query.summary(registry, actor, filters);
    }

    @Transactional(readOnly = true)
    public Capabilities capabilities(PlatformPrincipal principal) {
        String actor = authorizedActor(principal, READ);
        if (!readyFor(registry)) {
            return new Capabilities("", List.of(), List.of());
        }
        var namespaces = hasScope(principal, DRAFT) ? query.draftNamespaces(actor) : List.<String>of();
        return new Capabilities(registry, namespaces, namespaces.isEmpty() ? List.of() : externalAuthorities);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Asset asset(PlatformPrincipal principal, Type type, String stableId) {
        String actor = actor(principal, READ);
        return project(requireAsset(type, stableId, actor), principal);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Page<Draft> versions(PlatformPrincipal principal, Type type, String stableId, int page, int size) {
        String actor = actor(principal, READ);
        return query.versions(requireAsset(type, stableId, actor), actor, page, size);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Draft version(PlatformPrincipal principal, Type type, String stableId, String versionId) {
        String actor = actor(principal, READ);
        Asset asset = requireAsset(type, stableId, actor);
        Draft version = requireVersion(asset, actor, versionId);
        if (asset.sourceMode() != SourceMode.native_registry || type != Type.skill
                || (!"PUBLISHED".equals(version.nativeState()) && !"YANKED".equals(version.nativeState()))) {
            return version;
        }
        var snapshot = skillSnapshots.load(Long.parseLong(version.versionRef().immutableVersionId()));
        return new Draft(version.versionRef(), version.resolvedVersion(), version.governanceState(), version.nativeState(),
                snapshot, version.testEvidenceRefs(), version.descriptor(), version.revision(), version.createdAt());
    }

    @Transactional
    public DraftResult register(PlatformPrincipal principal, RegisterRequest input) {
        String actor = actor(principal, DRAFT);
        if (input == null || input.assetType() == null || input.risk() == null || input.visibility() == null
                || !validId(input.namespace()) || !validText(input.name(), 256)
                || (input.businessCategory() != null && !validText(input.businessCategory(), 128))) {
            throw CatalogException.invalid();
        }
        String authority = validateAuthority(input);
        DraftContent content = draftContent(input.sourceMode(), input.version());
        long namespaceId = query.lockDraftNamespace(actor, input.namespace(), true)
                .orElseThrow(CatalogException::unavailable);
        var ref = new AssetRef(registry, input.assetType(), UUID.randomUUID().toString());
        var asset = new Registration(namespaceId, actor, ref, input.name().strip(), input.businessCategory(),
                input.risk(), input.visibility(), input.sourceMode(), authority, input.externalAssetId());
        if (!drafts.insertAsset(asset)) {
            throw CatalogException.conflict();
        }
        VersionRef versionRef = insertVersion(ref, content, actor);
        Asset stored = requireAsset(ref.assetType(), ref.stableId(), actor);
        return new DraftResult(project(stored, principal), requireVersion(stored, actor, versionRef.immutableVersionId()));
    }

    @Transactional
    public Draft addVersion(PlatformPrincipal principal, Type type, String stableId, VersionRequest input) {
        String actor = actor(principal, DRAFT);
        Asset asset = requireWritableAsset(type, stableId, actor);
        VersionRef ref = insertVersion(asset.assetRef(), draftContent(asset.sourceMode(), input), actor);
        return requireVersion(asset, actor, ref.immutableVersionId());
    }

    @Transactional
    public Draft editVersion(PlatformPrincipal principal, Type type, String stableId, String versionId, EditRequest input) {
        String actor = actor(principal, DRAFT);
        Asset asset = requireWritableAsset(type, stableId, actor);
        Draft version = requireVersion(asset, actor, versionId);
        if (input == null || input.expectedRevision() == null || input.expectedRevision() < 1) {
            throw CatalogException.invalid();
        }
        DraftContent content = draftContent(asset.sourceMode(), input.version());
        try {
            if (!drafts.updateVersion(version.versionRef(), content, input.expectedRevision())) {
                throw CatalogException.conflict();
            }
        } catch (DuplicateKeyException duplicate) {
            throw CatalogException.conflict();
        }
        auditDraft(actor, "GOVERNANCE_DRAFT_UPDATED", version.versionRef());
        return requireVersion(asset, actor, versionId);
    }

    boolean readyFor(String registryId) {
        return enabled && validId(registry) && registry.equals(registryId);
    }

    private String actor(PlatformPrincipal principal, String scope) {
        String actor = authorizedActor(principal, scope);
        if (!readyFor(registry)) {
            throw CatalogException.disabled();
        }
        return actor;
    }

    private String authorizedActor(PlatformPrincipal principal, String scope) {
        if (principal == null || principal.userId() == null || principal.userId().isBlank()
                || users.findById(principal.userId()).filter(user -> user.isActive()).isEmpty()) {
            throw CatalogException.unauthenticated();
        }
        if (!hasScope(principal, scope)) {
            throw CatalogException.forbidden();
        }
        return principal.userId();
    }

    private boolean hasScope(PlatformPrincipal principal, String scope) {
        return !"api_token".equals(principal.oauthProvider())
                || (principal.tokenCapabilities() != null
                    && principal.tokenCapabilities().contains(scope));
    }

    private Asset requireAsset(Type type, String stableId, String actor) {
        if (!validId(stableId)) {
            throw CatalogException.invalid();
        }
        return query.asset(new AssetRef(registry, type, stableId), actor)
                .orElseThrow(CatalogException::unavailable);
    }

    private Asset requireWritableAsset(Type type, String stableId, String actor) {
        Asset first = requireAsset(type, stableId, actor);
        if (!first.canDraft()) {
            throw CatalogException.forbidden();
        }
        query.lockDraftNamespace(actor, first.namespace(), false).orElseThrow(CatalogException::unavailable);
        Asset locked = requireAsset(type, stableId, actor);
        if (!locked.canDraft() || !locked.namespace().equals(first.namespace())
                || (locked.sourceMode() == SourceMode.external && !externalAuthorities.contains(locked.authorityId()))) {
            throw CatalogException.forbidden();
        }
        return locked;
    }

    private Draft requireVersion(Asset asset, String actor, String versionId) {
        if (!fixedId(versionId)) {
            throw CatalogException.invalid();
        }
        return query.version(asset, actor, versionId).orElseThrow(CatalogException::unavailable);
    }

    private Asset project(Asset asset, PlatformPrincipal principal) {
        SourceHealth health = sourceHealth(asset, principal.userId());
        boolean canDraft = asset.canDraft() && hasScope(principal, DRAFT)
                && (asset.sourceMode() != SourceMode.external || externalAuthorities.contains(asset.authorityId()));
        return new Asset(asset.assetRef(), asset.namespace(), asset.name(), asset.businessCategory(),
                asset.creatorId(), asset.maintainerIds(), asset.ownerId(), asset.risk(), asset.visibility(),
                asset.sourceMode(), asset.authorityId(), asset.approvedVersionRef(), health, asset.state(),
                canDraft, asset.nativeLocation(), asset.externalAssetId());
    }

    SourceHealth sourceHealth(Asset asset, String actor) {
        if (asset.sourceMode() != SourceMode.external || !externalAuthorities.contains(asset.authorityId())) {
            return SourceHealth.unverified();
        }
        var reader = observations.getIfUnique();
        if (reader == null) {
            return SourceHealth.unverified();
        }
        var observation = reader.find(asset.assetRef(), asset.authorityId(), asset.externalAssetId()).orElse(null);
        if (observation == null || observation.checkedAt() == null
                || observation.checkedAt().isAfter(clock.instant())) {
            return SourceHealth.unverified();
        }
        if (observation.outcome() == CatalogSourceObservationReader.Outcome.UNAVAILABLE) {
            return new SourceHealth(HealthState.unavailable, null, observation.checkedAt());
        }
        if (observation.outcome() != CatalogSourceObservationReader.Outcome.OBSERVED
                || !fixedId(observation.observedRevision())) {
            return SourceHealth.unverified();
        }
        var baseline = asset.approvedVersionRef() == null
                ? query.versions(asset, actor, 0, 1).items().stream().findFirst()
                : query.version(asset, actor, asset.approvedVersionRef().immutableVersionId());
        String expected = baseline.map(version -> version.sourceSnapshot().externalRevision()).orElse(null);
        if (!fixedId(expected)) {
            return SourceHealth.unverified();
        }
        HealthState state = expected.equals(observation.observedRevision()) ? HealthState.healthy : HealthState.drifted;
        return new SourceHealth(state, observation.observedRevision(), observation.checkedAt());
    }

    private VersionRef insertVersion(AssetRef asset, DraftContent content, String actor) {
        var ref = new VersionRef(asset, UUID.randomUUID().toString());
        if (!drafts.insertVersion(ref, content, actor)) {
            throw CatalogException.conflict();
        }
        auditDraft(actor, "GOVERNANCE_DRAFT_CREATED", ref);
        return ref;
    }

    private void auditDraft(String actor, String action, VersionRef ref) {
        audit.record(actor, action, "GOVERNANCE_ASSET", null, requestId.current(), null, null, AuditDetail.builder()
                .put("registryId", ref.assetRef().registryId())
                .put("assetType", ref.assetRef().assetType().name())
                .put("stableId", ref.assetRef().stableId())
                .put("immutableVersionId", ref.immutableVersionId()).build());
    }

    private String validateAuthority(RegisterRequest input) {
        if (input.sourceMode() == SourceMode.external
                && validId(input.externalAssetId()) && validId(input.authorityId())) {
            if (!externalAuthorities.contains(input.authorityId())) {
                throw CatalogException.forbidden();
            }
            return input.authorityId();
        }
        if (input.sourceMode() == SourceMode.descriptor && input.externalAssetId() == null
                && (input.authorityId() == null || registry.equals(input.authorityId()))
                && input.assetType() != Type.skill && input.assetType() != Type.suite
                && input.assetType() != Type.knowledge) {
            return registry;
        }
        throw CatalogException.invalid();
    }

    private DraftContent draftContent(SourceMode mode, VersionRequest input) {
        if (input == null || !fixedId(input.resolvedVersion())) {
            throw CatalogException.invalid();
        }
        if (mode == SourceMode.external && fixedId(input.externalRevision()) && input.descriptor() == null) {
            return new DraftContent(input.resolvedVersion(), input.externalRevision(), null);
        }
        if (mode == SourceMode.descriptor && input.externalRevision() == null
                && input.descriptor() != null && validText(input.descriptor().description(), 2048)) {
            return new DraftContent(input.resolvedVersion(), null, new Descriptor(input.descriptor().description().strip()));
        }
        throw CatalogException.invalid();
    }

    private void validateFilters(Filters filters) {
        for (String value : new String[]{ filters.q(), filters.namespace(), filters.ownerId(), filters.businessCategory() }) {
            if (value != null && !value.isEmpty() && !validText(value, 256)) {
                throw CatalogException.invalid();
            }
        }
    }

    private boolean validText(String value, int max) {
        return value != null && !value.isBlank() && value.length() <= max
                && value.codePoints().noneMatch(c -> Character.isISOControl(c) && c != '\n');
    }
}
