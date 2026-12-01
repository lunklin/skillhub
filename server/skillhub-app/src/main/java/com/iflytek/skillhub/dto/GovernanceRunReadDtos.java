package com.iflytek.skillhub.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.iflytek.skillhub.domain.governance.CatalogAsset.VersionRef;
import com.iflytek.skillhub.domain.governance.feedback.RunFeedback.Category;
import com.iflytek.skillhub.domain.governance.feedback.RunFeedback.RunRef;
import com.iflytek.skillhub.domain.governance.feedback.RunFeedback.Status;
import com.iflytek.skillhub.domain.governance.ingest.RunEvent;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public final class GovernanceRunReadDtos {
    private GovernanceRunReadDtos() {}

    public record RunPage<T>(List<T> items, long total, int page, int size) {}

    public record RunActor(String kind, String id) {}

    public record RunItem(RunRef runRef, VersionRef versionRef, String namespace, String resolvedVersion,
                          RunActor actor, RunEvent.Evidence evidence, String state,
                          @JsonFormat(shape = JsonFormat.Shape.STRING) Instant startedAt,
                          @JsonFormat(shape = JsonFormat.Shape.STRING) Instant firstReceivedAt,
                          RunRef root, RunRef parent) {}

    public record TimelineEvent(long sequence, RunEvent.Type eventType,
                                @JsonFormat(shape = JsonFormat.Shape.STRING) Instant occurredAt,
                                RunEvent.Evidence evidence, RunEvent.ErrorCategory errorCategory,
                                Long durationMs) {}

    public record RunDetail(RunItem run, List<TimelineEvent> timeline, RunPage<FeedbackEntry> feedback) {}

    public record ActorCounts(long people, long services, long unknownRuns) {}

    public record VersionCount(VersionRef versionRef, long count) {}

    public record RunCoverage(String sourceStatus, Double coverageRate, Long downloads, Long installs) {}

    public record RunSummary(@JsonFormat(shape = JsonFormat.Shape.STRING) Instant from,
                             @JsonFormat(shape = JsonFormat.Shape.STRING) Instant to,
                             String disclosure, Long runCount, Long workCount, Long assetRunCount,
                             Long successDenominator, Double successRate,
                             Map<String, Long> byState, Map<String, Long> byEvidence, ActorCounts activeActors,
                             Map<String, Long> bySource, List<VersionCount> byVersion, RunCoverage coverage) {}

    // Exactly one of runRef and versionRef is supplied on input and returned as the primary target.
    public record FeedbackTarget(RunRef runRef, VersionRef versionRef) {}

    public record FeedbackCreateRequest(FeedbackTarget target, Category category, Integer rating, String summary) {}

    public record FeedbackUpdateRequest(String assigneeId, Status status, Long expectedRevision) {}

    public record FeedbackEntry(String feedbackId, FeedbackTarget target, VersionRef versionRef, Category category,
                                Integer rating, String summary, String authorId, String assigneeId, Status status,
                                long revision, @JsonFormat(shape = JsonFormat.Shape.STRING) Instant createdAt,
                                @JsonFormat(shape = JsonFormat.Shape.STRING) Instant updatedAt) {}
}
