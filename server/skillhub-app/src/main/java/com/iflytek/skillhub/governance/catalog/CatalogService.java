package com.iflytek.skillhub.governance.catalog;

import static com.iflytek.skillhub.domain.governance.CatalogAsset.*;
import static com.iflytek.skillhub.governance.catalog.CatalogDtos.*;
import static com.iflytek.skillhub.domain.governance.CatalogVersionRelations.*;

import com.iflytek.skillhub.auth.rbac.PlatformPrincipal;
import com.iflytek.skillhub.domain.audit.AuditDetail;
import com.iflytek.skillhub.domain.audit.AuditLogService;
import com.iflytek.skillhub.domain.governance.CatalogDraftRepository;
import com.iflytek.skillhub.domain.governance.CatalogVersionRelations;
import com.iflytek.skillhub.domain.governance.CatalogVersionRelationRepository;
import com.iflytek.skillhub.domain.user.UserAccountRepository;
import com.iflytek.skillhub.observability.RequestIdAccessor;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Objects;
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
    public static final String REVIEW = "governance:asset:review";

    private final CatalogQueryRepository query;
    private final CatalogDraftRepository drafts;
    private final CatalogNativeSkillSnapshot skillSnapshots;
    private final CatalogVersionRelationRepository relations;
    private final CatalogRelationGraph graph;
    private final List<String> reviewDelegations;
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
                          Clock clock, UserAccountRepository users, CatalogVersionRelationRepository relations,
                          CatalogRelationGraph graph,
                          @Value("${skillhub.governance.catalog.enabled:false}") boolean enabled,
                          @Value("${skillhub.governance.registry-id:}") String registry,
                          @Value("${skillhub.governance.catalog.external-authorities:}") String externalAuthorities,
                          @Value("${skillhub.governance.catalog.review-delegations:}") String reviewDelegations) {
        this.query = query;
        this.drafts = drafts;
        this.skillSnapshots = skillSnapshots;
        this.relations = relations;
        this.graph = graph;
        this.reviewDelegations = Arrays.stream(reviewDelegations.split(",")).map(String::strip)
                .filter(grant -> grant.indexOf('=') > 0).distinct().toList();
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
        var versions = query.versions(requireAsset(type, stableId, actor), actor, page, size);
        return new Page<>(versions.items().stream().map(version -> visibleVersion(version, actor, false)).toList(),
                versions.total(), page, size);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Draft version(PlatformPrincipal principal, Type type, String stableId, String versionId) {
        String actor = actor(principal, READ);
        return visibleVersion(requireReadableVersion(type, stableId, versionId, actor), actor, true);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public VersionDiff diff(PlatformPrincipal principal, Type type, String stableId, String versionId, String against) {
        String actor = actor(principal, READ);
        Draft after = visibleVersion(requireReadableVersion(type, stableId, versionId, actor), actor, true);
        Draft before = visibleVersion(requireReadableVersion(type, stableId, against, actor), actor, true);
        return new VersionDiff(before, after, addedEdges(after, before), addedEdges(before, after));
    }

    private List<Edge> addedEdges(Draft version, Draft other) {
        var comparison = new HashSet<Edge>();
        for (Edge edge : other.edges()) {
            comparison.add(withoutOrigin(edge));
        }
        return version.edges().stream().filter(edge -> !comparison.contains(withoutOrigin(edge))).toList();
    }

    private Edge withoutOrigin(Edge edge) {
        return new Edge(null, edge.to(), edge.kind(), edge.required(), edge.role(), edge.stepId(), edge.displaySnapshot());
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public RelationPage relations(PlatformPrincipal principal, Type type, String stableId, String versionId,
                                  boolean reverse, int depth, int page, int size) {
        String actor = actor(principal, READ);
        if (depth < 1 || depth > CatalogRelationGraph.MAX_DEPTH || page < 0 || size < 1 || size > 100) {
            throw CatalogException.invalid();
        }
        Draft origin = requireReadableVersion(type, stableId, versionId, actor);
        return graph.visibleRelations(origin.versionRef(), actor, reverse, depth, page, size);
    }

    private Draft visibleVersion(Draft version, String actor, boolean includeSnapshot) {
        SourceSnapshot snapshot = version.sourceSnapshot();
        if (includeSnapshot && version.versionRef().assetRef().assetType() == Type.skill
                && ("PUBLISHED".equals(version.nativeState()) || "YANKED".equals(version.nativeState()))) {
            snapshot = skillSnapshots.load(Long.parseLong(version.versionRef().immutableVersionId()));
        }
        return version.withDetails(snapshot, graph.visibleEdges(version.versionRef(), actor));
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
        DraftContent content = draftContent(input.assetType(), input.sourceMode(), input.version(), null);
        long namespaceId = query.lockDraftNamespace(actor, input.namespace(), true)
                .orElseThrow(CatalogException::unavailable);
        var ref = new AssetRef(registry, input.assetType(), UUID.randomUUID().toString());
        var asset = new Registration(namespaceId, actor, ref, input.name().strip(), input.businessCategory(),
                input.risk(), input.visibility(), input.sourceMode(), authority, input.externalAssetId());
        if (!drafts.insertAsset(asset)) {
            throw CatalogException.conflict();
        }
        VersionRef versionRef = insertVersion(ref, content, input.version().edges(), actor);
        Asset stored = requireAsset(ref.assetType(), ref.stableId(), actor);
        Draft version = requireVersion(stored, actor, versionRef.immutableVersionId());
        return new DraftResult(project(stored, principal), visibleVersion(version, actor, false));
    }

    @Transactional
    public Draft addVersion(PlatformPrincipal principal, Type type, String stableId, VersionRequest input) {
        String actor = actor(principal, DRAFT);
        Asset asset = requireWritableAsset(type, stableId, actor);
        VersionRef ref = insertVersion(asset.assetRef(), draftContent(type, asset.sourceMode(), input, null),
                input.edges(), actor);
        return visibleVersion(requireVersion(asset, actor, ref.immutableVersionId()), actor, false);
    }

    @Transactional
    public Draft editVersion(PlatformPrincipal principal, Type type, String stableId, String versionId, EditRequest input) {
        String actor = actor(principal, DRAFT);
        Asset asset = requireWritableAsset(type, stableId, actor);
        Draft version = requireVersion(asset, actor, versionId);
        long expected = revision(input == null ? null : input.expectedRevision());
        DraftContent content = draftContent(type, asset.sourceMode(), input.version(), version.descriptor());
        List<Edge> edges = validateEdges(version.versionRef(), input.version().edges());
        try {
            if (!drafts.updateVersion(version.versionRef(), content, expected)) {
                throw CatalogException.conflict();
            }
        } catch (DuplicateKeyException duplicate) {
            throw CatalogException.conflict();
        }
        if (input.version().edges() != null) {
            var ref = version.versionRef();
            var stored = new HashSet<>(relations.outgoing(ref));
            var requested = new HashSet<>(edges);
            var removed = graph.visibleEdges(ref, actor).stream()
                    .filter(edge -> !requested.contains(edge)).toList();
            var added = edges.stream().filter(edge -> !stored.contains(edge)).toList();
            if (stored.size() - removed.size() + added.size() > MAX_EDGES) {
                throw CatalogException.invalid();
            }
            relations.updateEdges(ref, removed, added);
        }
        auditVersion(actor, "GOVERNANCE_DRAFT_UPDATED", version.versionRef());
        return visibleVersion(requireVersion(asset, actor, versionId), actor, false);
    }

    @Transactional
    public Draft submit(PlatformPrincipal principal, Type type, String stableId, String versionId, SubmitRequest input) {
        String actor = actor(principal, DRAFT);
        Asset asset = requireWritableAsset(type, stableId, actor);
        Draft version = requireVersion(asset, actor, versionId);
        long expected = revision(input == null ? null : input.expectedRevision());
        requireTransition(version, expected, State.draft);
        validateSubmission(asset, version, relations.outgoing(version.versionRef()));
        transition(version, expected, State.draft, State.pending);
        auditVersion(actor, "GOVERNANCE_VERSION_SUBMITTED", version.versionRef());
        return visibleVersion(requireVersion(asset, actor, versionId), actor, false);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ReviewResult review(PlatformPrincipal principal, Type type, String stableId, String versionId, ReviewRequest input) {
        String actor = actor(principal, REVIEW);
        long expected = revision(input == null ? null : input.expectedRevision());
        if (input.decision() == null) {
            throw CatalogException.invalid();
        }
        relations.lockExecutionGraph();
        if (!query.lockActiveActor(actor)) {
            throw CatalogException.unauthenticated();
        }
        Asset asset = requireAsset(type, stableId, actor);
        requireVersion(asset, actor, versionId);
        if (!canReview(principal, asset)) {
            throw CatalogException.forbidden();
        }
        query.lockDraftNamespace(actor, asset.namespace(), false).orElseThrow(CatalogException::unavailable);
        asset = requireAsset(type, stableId, actor);
        Draft version = requireVersion(asset, actor, versionId);
        if (!canReview(principal, asset)) {
            throw CatalogException.forbidden();
        }
        Decision decision = input.decision();
        requireTransition(version, expected, decision.from());
        VersionRef ref = version.versionRef();
        if (decision == Decision.APPROVE) {
            var edges = relations.outgoing(ref);
            validateSubmission(asset, version, edges);
            if (!verifiableRevision(asset, version)) {
                throw CatalogException.conflict();
            }
            graph.validateApproval(ref, edges, actor, this::verifiableRevision);
        }
        transition(version, expected, decision.from(), decision.to());
        if (decision == Decision.APPROVE) {
            relations.setApproval(ref);
        } else if (decision == Decision.DISABLE || decision == Decision.ARCHIVE) {
            relations.clearApproval(ref);
        }
        String action = switch (decision) {
            case RETURN -> "GOVERNANCE_VERSION_RETURNED";
            case APPROVE -> "GOVERNANCE_VERSION_APPROVED";
            case DISABLE -> "GOVERNANCE_VERSION_DISABLED";
            case ARCHIVE -> "GOVERNANCE_VERSION_ARCHIVED";
        };
        auditVersion(actor, action, ref);
        return new ReviewResult(visibleVersion(requireVersion(asset, actor, versionId), actor, false),
                requireAsset(type, stableId, actor).approvedVersionRef());
    }

    private long revision(Long expected) {
        if (expected == null || expected < 1) {
            throw CatalogException.invalid();
        }
        return expected;
    }

    private void requireTransition(Draft version, long expected, State from) {
        if (version.governanceState() != from || !Objects.equals(version.revision(), expected)) {
            throw CatalogException.conflict();
        }
    }

    private void transition(Draft version, long expected, State from, State to) {
        if (!relations.transition(version.versionRef(), expected, from, to)) {
            throw CatalogException.conflict();
        }
    }

    private void validateSubmission(Asset asset, Draft version, List<Edge> edges) {
        if (asset.sourceMode() != SourceMode.descriptor) {
            return;
        }
        Descriptor descriptor = version.descriptor();
        if (asset.assetRef().assetType() == Type.workflow && (descriptor.workflow() == null
                || !Objects.equals(asset.ownerId(), descriptor.workflow().ownerId())
                || !CatalogVersionRelations.validWorkflow(descriptor.workflow(), edges))) {
            throw CatalogException.conflict();
        }
        if (asset.assetRef().assetType() == Type.contract && descriptor.contract() == null) {
            throw CatalogException.conflict();
        }
    }

    private boolean canReview(PlatformPrincipal principal, Asset asset) {
        return asset.sourceMode() != SourceMode.native_registry && hasScope(principal, REVIEW)
                && reviewDelegations.contains(asset.namespace() + "=" + principal.userId())
                && query.activeMember(asset.namespace(), principal.userId());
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

    private Draft requireReadableVersion(Type type, String stableId, String versionId, String actor) {
        if (!validId(stableId) || !fixedId(versionId)) {
            throw CatalogException.invalid();
        }
        var ref = new AssetRef(registry, type, stableId);
        var live = query.asset(ref, actor);
        if (live.isPresent()) {
            return requireVersion(live.get(), actor, versionId);
        }
        return query.deletedSkillVersion(new VersionRef(ref, versionId), actor)
                .map(CatalogQueryRepository.DeletedSkillVersion::version).orElseThrow(CatalogException::unavailable);
    }

    private Asset project(Asset asset, PlatformPrincipal principal) {
        SourceHealth health = sourceHealth(asset, principal.userId());
        boolean canDraft = asset.canDraft() && hasScope(principal, DRAFT)
                && (asset.sourceMode() != SourceMode.external || externalAuthorities.contains(asset.authorityId()));
        return new Asset(asset.assetRef(), asset.namespace(), asset.name(), asset.businessCategory(),
                asset.creatorId(), asset.maintainerIds(), asset.ownerId(), asset.risk(), asset.visibility(),
                asset.sourceMode(), asset.authorityId(), asset.approvedVersionRef(), health, asset.state(),
                canDraft, canReview(principal, asset), asset.nativeLocation(), asset.externalAssetId());
    }

    SourceHealth sourceHealth(Asset asset, String actor) {
        var observation = observation(asset, false);
        if (observation == null) {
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

    private boolean verifiableRevision(Asset asset, Draft version) {
        if (asset.sourceMode() != SourceMode.external) {
            return true;
        }
        return matchesExternalObservation(asset, version, true);
    }

    boolean matchesExternalObservation(Asset asset, Draft version, boolean lock) {
        var observation = observation(asset, lock);
        return observation != null && observation.outcome() == CatalogSourceObservationReader.Outcome.OBSERVED
                && fixedId(observation.observedRevision())
                && observation.observedRevision().equals(version.sourceSnapshot().externalRevision());
    }

    private CatalogSourceObservationReader.Observation observation(Asset asset, boolean lock) {
        if (asset.sourceMode() != SourceMode.external || !externalAuthorities.contains(asset.authorityId())) {
            return null;
        }
        var reader = observations.getIfUnique();
        if (reader == null) {
            return null;
        }
        var result = (lock ? reader.lockObservation(asset.assetRef(), asset.authorityId(), asset.externalAssetId())
                : reader.find(asset.assetRef(), asset.authorityId(), asset.externalAssetId())).orElse(null);
        return result == null || result.checkedAt() == null || result.checkedAt().isAfter(clock.instant()) ? null : result;
    }

    private VersionRef insertVersion(AssetRef asset, DraftContent content, List<EdgeRequest> input, String actor) {
        var ref = new VersionRef(asset, UUID.randomUUID().toString());
        var edges = validateEdges(ref, input);
        if (!drafts.insertVersion(ref, content, actor)) {
            throw CatalogException.conflict();
        }
        relations.insertEdges(ref, edges);
        auditVersion(actor, "GOVERNANCE_DRAFT_CREATED", ref);
        return ref;
    }

    private void auditVersion(String actor, String action, VersionRef ref) {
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

    private DraftContent draftContent(Type type, SourceMode mode, VersionRequest input, Descriptor previous) {
        if (input == null || !fixedId(input.resolvedVersion())) {
            throw CatalogException.invalid();
        }
        if (mode == SourceMode.external && fixedId(input.externalRevision()) && input.descriptor() == null) {
            return new DraftContent(input.resolvedVersion(), input.externalRevision(), null);
        }
        var descriptor = input.descriptor();
        if (mode != SourceMode.descriptor || input.externalRevision() != null || descriptor == null
                || !validText(descriptor.description(), 2048)) {
            throw CatalogException.invalid();
        }
        Workflow workflow = descriptor.workflow();
        Contract contract = descriptor.contract();
        if (workflow != null && (type != Type.workflow || !validWorkflowFields(workflow))
                || contract != null && (type != Type.contract || !validContractFields(contract))) {
            throw CatalogException.invalid();
        }
        if (previous != null) {
            workflow = workflow == null ? previous.workflow() : workflow;
            contract = contract == null ? previous.contract() : contract;
        }
        return new DraftContent(input.resolvedVersion(), null,
                new Descriptor(descriptor.description().strip(), workflow, contract));
    }

    private boolean validWorkflowFields(Workflow workflow) {
        if (!validText(workflow.goal(), 2048) || !validText(workflow.ownerId(), 128)
                || !validText(workflow.trigger(), 2048) || !validId(workflow.entryStepId())
                || workflow.steps() == null || workflow.steps().isEmpty() || workflow.steps().size() > MAX_STEPS) {
            return false;
        }
        return workflow.steps().stream().allMatch(step -> step != null && validId(step.stepId()) && validId(step.type())
                && step.dependsOn() != null && step.dependsOn().size() <= MAX_STEPS
                && step.dependsOn().stream().allMatch(id -> validId(id)) && step.humanConfirmation() != null
                && validText(step.errorHandoff(), 2048));
    }

    private boolean validContractFields(Contract contract) {
        return validText(contract.purpose(), 2048) && validText(contract.input(), 2048)
                && validText(contract.output(), 2048) && validText(contract.acceptance(), 2048)
                && validText(contract.handoff(), 2048);
    }

    private List<Edge> validateEdges(VersionRef from, List<EdgeRequest> requests) {
        if (requests == null) {
            return List.of();
        }
        if (requests.size() > MAX_EDGES) {
            throw CatalogException.invalid();
        }
        var edges = new ArrayList<Edge>(requests.size());
        var unique = new HashSet<Edge>();
        for (EdgeRequest request : requests) {
            if (request == null || request.to() == null || request.to().assetRef() == null
                    || request.kind() == null || request.required() == null || !validId(request.role())
                    || request.stepId() != null && !validId(request.stepId())
                    || request.displaySnapshot() != null && !validText(request.displaySnapshot(), 256)) {
                throw CatalogException.invalid();
            }
            AssetRef target = request.to().assetRef();
            if (target.assetType() == null || !validId(target.stableId()) || !fixedId(request.to().immutableVersionId())
                    || !validId(target.registryId())
                    || !CatalogVersionRelations.allows(from.assetRef().assetType(), target.assetType(),
                            request.kind(), request.required())) {
                throw CatalogException.invalid();
            }
            if (!readyFor(target.registryId())) {
                throw CatalogException.unavailable();
            }
            var edge = new Edge(from, request.to(), request.kind(), request.required(), request.role(), request.stepId(),
                    request.displaySnapshot());
            if (!unique.add(edge)) {
                throw CatalogException.invalid();
            }
            edges.add(edge);
        }
        return edges;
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
