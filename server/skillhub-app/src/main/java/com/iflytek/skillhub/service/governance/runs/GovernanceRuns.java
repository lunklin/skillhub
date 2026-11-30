package com.iflytek.skillhub.service.governance.runs;

import com.iflytek.skillhub.auth.rbac.PlatformPrincipal;
import com.iflytek.skillhub.domain.governance.CatalogAsset.VersionRef;
import com.iflytek.skillhub.domain.governance.feedback.RunFeedback.RunRef;
import com.iflytek.skillhub.dto.GovernanceRunReadDtos.*;
import com.iflytek.skillhub.governance.catalog.RunTargetVersionReader.VisibleVersion;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

import static com.iflytek.skillhub.domain.governance.ingest.GovernanceFailure.Reason.*;

@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class GovernanceRuns {
    private final GovernanceRunAccess access;
    private final RunReadQueryRepository query;
    private final GovernanceFeedback feedback;
    private final Clock clock;

    GovernanceRuns(GovernanceRunAccess access, RunReadQueryRepository query, GovernanceFeedback feedback, Clock clock) {
        this.access = access;
        this.query = query;
        this.feedback = feedback;
        this.clock = clock;
    }

    public RunPage<RunItem> list(PlatformPrincipal principal, RunReadFilter filter, int page, int size) {
        String actor = access.actor(principal, GovernanceRunAccess.READ);
        if (aggregateOnly(query.grants(access.registry(), actor))) {
            throw FORBIDDEN.failure();
        }
        Instant now = clock.instant();
        var items = new ArrayList<RunItem>(size);
        long[] total = {0};
        long offset = (long) page * size;
        visit(actor, filter, filter.window(now, false), now, false, row -> {
            if (total[0] >= offset && items.size() < size) {
                items.add(display(row, actor));
            }
            total[0]++;
        });
        return new RunPage<>(List.copyOf(items), total[0], page, size);
    }

    public RunSummary summary(PlatformPrincipal principal, RunReadFilter filter, boolean requestedAggregate) {
        String actor = access.actor(principal, GovernanceRunAccess.READ);
        var grants = query.grants(access.registry(), actor);
        if (requestedAggregate && !grants.contains(RunReadQueryRepository.Access.AGGREGATE)) {
            throw FORBIDDEN.failure();
        }
        boolean aggregate = requestedAggregate || aggregateOnly(grants);
        if (aggregate && !filter.empty()) {
            throw FORBIDDEN.failure();
        }
        Instant now = clock.instant();
        var window = filter.window(now, aggregate);
        var statistics = new RunStatistics(aggregate);
        visit(actor, filter, window, now, aggregate, statistics::add);
        String sourceStatus = "unknown";
        if (!aggregate && !grants.isEmpty()) {
            boolean connected = query.connectedVersions(access.registry(), actor, filter).stream()
                    .anyMatch(source -> access.sourceVersionVisible(source, actor));
            sourceStatus = statistics.hasRuns() ? "visible_returns" : connected ? "no_visible_returns" : "not_connected";
        }
        return statistics.summary(window, sourceStatus);
    }

    public RunDetail detail(PlatformPrincipal principal, RunRef ref, int feedbackPage) {
        String actor = access.actor(principal, GovernanceRunAccess.READ);
        var run = access.run(ref, actor).orElseThrow(RESOURCE_UNAVAILABLE::failure);
        return new RunDetail(display(run, actor), query.timeline(run), feedback.visible(run.anchor(), actor, feedbackPage, 20));
    }

    private static boolean aggregateOnly(List<RunReadQueryRepository.Access> grants) {
        return grants.size() == 1 && grants.getFirst() == RunReadQueryRepository.Access.AGGREGATE;
    }

    private void visit(String actor, RunReadFilter filter, RunReadFilter.Window window, Instant now, boolean aggregate,
                       Consumer<RunReadQueryRepository.RunRow> consume) {
        Map<VersionRef, Optional<VisibleVersion>> cache = new HashMap<>();
        query.visit(access.registry(), actor, filter, window, access.incompleteBefore(now), aggregate, row -> {
            if (access.visible(row, actor, cache)) {
                consume.accept(row);
            }
        });
    }

    private RunItem display(RunReadQueryRepository.RunRow row, String actor) {
        RunRef root = null;
        RunRef parent = null;
        if (row.relationshipVerified() && row.rootId() != null) {
            root = visibleReference(row.ref().sourceId(), row.rootId(), actor);
            if (root != null) {
                parent = row.rootId().equals(row.parentId()) ? root
                        : visibleReference(row.ref().sourceId(), row.parentId(), actor);
            }
        }
        return new RunItem(row.ref(), row.version(), row.namespace(), row.resolvedVersion(), row.actor(), row.evidence(),
                row.state().name().toLowerCase(Locale.ROOT), row.startedAt(), row.firstReceivedAt(), root, parent);
    }

    private RunRef visibleReference(String source, String run, String actor) {
        return access.run(new RunRef(source, run), actor).map(RunReadQueryRepository.RunRow::ref).orElse(null);
    }
}
