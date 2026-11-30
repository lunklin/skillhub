package com.iflytek.skillhub.domain.governance.feedback;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static com.iflytek.skillhub.domain.governance.feedback.RunFeedback.*;

public interface RunFeedbackRepository {
    record Grant(boolean canSubmit, boolean canHandle) {}
    record ApprovedSummary(Category category, String summary) {}

    Optional<String> defaultAssignee(String registry, long namespaceId);
    Optional<Grant> grant(String registry, long namespaceId, String userId);
    boolean permitsSummary(String registry, long namespaceId, Category category, String summary);
    List<ApprovedSummary> approvedSummaries(String registry, long namespaceId);
    Optional<RunFeedback> find(String registry, long id);
    List<RunFeedback> visible(Anchor anchor, String actor, int page, int size);
    long countVisible(Anchor anchor, String actor);
    RunFeedback insert(Anchor anchor, String author, String assignee, Category category, Integer rating,
                       String summary, Instant now);
    Optional<RunFeedback> update(RunFeedback current, String assignee, Status status, long expectedRevision, Instant now);
}
