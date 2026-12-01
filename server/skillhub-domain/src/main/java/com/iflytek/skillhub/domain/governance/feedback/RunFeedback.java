package com.iflytek.skillhub.domain.governance.feedback;

import com.iflytek.skillhub.domain.governance.CatalogAsset.VersionRef;

import java.time.Instant;

/** L2 feedback for an immutable version, optionally anchored to one accepted Run. */
public record RunFeedback(long id, Anchor anchor, String authorId, String assigneeId,
                          Category category, Integer rating, String summary, Status status,
                          long revision, Instant createdAt, Instant updatedAt) {
    public enum Category { issue, suggestion, rating }
    public enum Status { open, in_progress, resolved }

    public record RunRef(String sourceId, String runId) {}

    public record Anchor(long namespaceId, VersionRef versionRef, RunRef runRef) {}

    public boolean mayTransitionTo(Status next) {
        return switch (status) {
            case open -> true;
            case in_progress -> next != Status.open;
            case resolved -> next == Status.resolved;
        };
    }
}
