package com.iflytek.skillhub.service.governance.runs;

import com.iflytek.skillhub.auth.rbac.PlatformPrincipal;
import com.iflytek.skillhub.domain.audit.AuditDetail;
import com.iflytek.skillhub.domain.audit.AuditLogService;
import com.iflytek.skillhub.domain.governance.CatalogAsset.VersionRef;
import com.iflytek.skillhub.domain.governance.feedback.RunFeedback;
import com.iflytek.skillhub.domain.governance.feedback.RunFeedback.Anchor;
import com.iflytek.skillhub.domain.governance.feedback.RunFeedback.Status;
import com.iflytek.skillhub.domain.governance.feedback.RunFeedbackRepository;
import com.iflytek.skillhub.domain.governance.feedback.RunFeedbackRepository.ApprovedSummary;
import com.iflytek.skillhub.domain.governance.feedback.RunFeedbackRepository.Grant;
import com.iflytek.skillhub.dto.GovernanceRunReadDtos.*;
import com.iflytek.skillhub.governance.catalog.CatalogService;
import com.iflytek.skillhub.observability.RequestIdAccessor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;

import static com.iflytek.skillhub.domain.governance.ingest.GovernanceFailure.Reason.*;

@Service
public class GovernanceFeedback {
    private final GovernanceRunAccess access;
    private final RunFeedbackRepository repository;
    private final AuditLogService audit;
    private final RequestIdAccessor requestId;
    private final Clock clock;

    GovernanceFeedback(GovernanceRunAccess access, RunFeedbackRepository repository, AuditLogService audit,
                       RequestIdAccessor requestId, Clock clock) {
        this.access = access;
        this.repository = repository;
        this.audit = audit;
        this.requestId = requestId;
        this.clock = clock;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public RunPage<FeedbackEntry> version(PlatformPrincipal principal, VersionRef ref, int page, int size) {
        String actor = access.actor(principal, CatalogService.READ);
        return visible(access.versionAnchor(ref, actor), actor, page, size);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<ApprovedSummary> options(PlatformPrincipal principal, FeedbackTarget target) {
        String actor = access.actor(principal, GovernanceRunAccess.WRITE_FEEDBACK);
        Anchor anchor = anchor(target, actor);
        submissionAssignee(anchor, actor);
        return repository.approvedSummaries(access.registry(), anchor.namespaceId());
    }

    @Transactional(isolation = Isolation.REPEATABLE_READ)
    public FeedbackEntry create(PlatformPrincipal principal, FeedbackCreateRequest input) {
        String actor = access.actor(principal, GovernanceRunAccess.WRITE_FEEDBACK);
        Anchor anchor = anchor(input.target(), actor);
        String assignee = submissionAssignee(anchor, actor);
        if (!repository.permitsSummary(access.registry(), anchor.namespaceId(), input.category(), input.summary())) {
            throw INVALID_INPUT.failure();
        }
        var saved = repository.insert(anchor, actor, assignee, input.category(), input.rating(), input.summary(), clock.instant());
        audit(actor, "GOVERNANCE_FEEDBACK_CREATED", saved);
        return response(saved);
    }

    @Transactional(isolation = Isolation.REPEATABLE_READ)
    public FeedbackEntry update(PlatformPrincipal principal, long id, FeedbackUpdateRequest input) {
        String actor = access.actor(principal, GovernanceRunAccess.WRITE_FEEDBACK);
        var current = repository.find(access.registry(), id).orElseThrow(RESOURCE_UNAVAILABLE::failure);
        var anchor = current.anchor();
        var currentGrant = repository.grant(access.registry(), anchor.namespaceId(), actor).orElse(new Grant(false, false));
        boolean mayHandle = current.assigneeId().equals(actor) && currentGrant.canHandle();
        boolean mayRead = current.authorId().equals(actor) && currentGrant.canSubmit();
        if ((!mayHandle && !mayRead) || !anchor.equals(anchor(target(anchor), actor))
                || !repository.permitsSummary(access.registry(), anchor.namespaceId(), current.category(), current.summary())) {
            throw RESOURCE_UNAVAILABLE.failure();
        }
        if (!mayHandle) {
            throw FORBIDDEN.failure();
        }
        Status status = input.status() == null ? current.status() : input.status();
        if (current.revision() != input.expectedRevision() || !current.mayTransitionTo(status)) {
            throw CONFLICT.failure();
        }
        String assignee = input.assigneeId() == null ? current.assigneeId() : input.assigneeId();
        requireEligibleAssignee(anchor, assignee);
        var updated = repository.update(current, assignee, status, input.expectedRevision(), clock.instant())
                .orElseThrow(CONFLICT::failure);
        audit(actor, "GOVERNANCE_FEEDBACK_UPDATED", updated);
        return response(updated);
    }

    RunPage<FeedbackEntry> visible(Anchor anchor, String actor, int page, int size) {
        var items = repository.visible(anchor, actor, page, size).stream().map(this::response).toList();
        return new RunPage<>(items, repository.countVisible(anchor, actor), page, size);
    }

    private Anchor anchor(FeedbackTarget target, String actor) {
        return target.runRef() == null ? access.versionAnchor(target.versionRef(), actor)
                : access.run(target.runRef(), actor).orElseThrow(RESOURCE_UNAVAILABLE::failure).anchor();
    }

    private String submissionAssignee(Anchor anchor, String actor) {
        String registry = access.registry();
        long namespace = anchor.namespaceId();
        if (!repository.grant(registry, namespace, actor).map(Grant::canSubmit).orElse(false)) {
            throw FORBIDDEN.failure();
        }
        String assignee = repository.defaultAssignee(registry, namespace).orElseThrow(FORBIDDEN::failure);
        requireEligibleAssignee(anchor, assignee);
        return assignee;
    }

    private void requireEligibleAssignee(Anchor anchor, String assignee) {
        if (!access.active(assignee)
                || !repository.grant(access.registry(), anchor.namespaceId(), assignee).map(Grant::canHandle).orElse(false)
                || !anchor.equals(anchor(target(anchor), assignee))) {
            throw RESOURCE_UNAVAILABLE.failure();
        }
    }

    private static FeedbackTarget target(Anchor anchor) {
        return anchor.runRef() == null ? new FeedbackTarget(null, anchor.versionRef()) : new FeedbackTarget(anchor.runRef(), null);
    }

    private FeedbackEntry response(RunFeedback entry) {
        return new FeedbackEntry(Long.toString(entry.id()), target(entry.anchor()), entry.anchor().versionRef(),
                entry.category(), entry.rating(), entry.summary(), entry.authorId(), entry.assigneeId(),
                entry.status(), entry.revision(), entry.createdAt(), entry.updatedAt());
    }

    private void audit(String actor, String action, RunFeedback entry) {
        var version = entry.anchor().versionRef();
        var detail = AuditDetail.builder()
                .put("registryId", version.assetRef().registryId())
                .put("assetType", version.assetRef().assetType().name())
                .put("stableId", version.assetRef().stableId())
                .put("immutableVersionId", version.immutableVersionId())
                .put("classification", "L2")
                .put("revision", entry.revision());
        if (entry.anchor().runRef() != null) {
            detail.put("sourceId", entry.anchor().runRef().sourceId()).put("runId", entry.anchor().runRef().runId());
        }
        audit.record(actor, action, "GOVERNANCE_FEEDBACK", entry.id(), requestId.current(), null, null, detail.build());
    }
}
