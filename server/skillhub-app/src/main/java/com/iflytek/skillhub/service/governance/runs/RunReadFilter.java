package com.iflytek.skillhub.service.governance.runs;

import com.iflytek.skillhub.domain.governance.CatalogAsset.Type;
import com.iflytek.skillhub.domain.governance.ingest.RunEvent.Evidence;
import com.iflytek.skillhub.domain.governance.ingest.RunProjection.State;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static com.iflytek.skillhub.domain.governance.ingest.GovernanceFailure.Reason.INVALID_INPUT;

public record RunReadFilter(Instant from, Instant to, Type assetType, String stableId, String immutableVersionId,
                            String sourceId, Evidence evidence, State state, String actorId) {
    public RunReadFilter {
        if ((from == null) != (to == null) || (from != null
                && (!from.isBefore(to) || Duration.between(from, to).compareTo(Duration.ofDays(90)) > 0))
                || (stableId != null && assetType == null)
                || (immutableVersionId != null && stableId == null)) {
            throw INVALID_INPUT.failure();
        }
    }

    boolean empty() {
        return from == null && assetType == null && sourceId == null && evidence == null && state == null && actorId == null;
    }

    Window window(Instant now, boolean aggregate) {
        if (aggregate) {
            var end = now.atOffset(ZoneOffset.UTC).toLocalDate().withDayOfMonth(1);
            return new Window(end.minusMonths(1).atStartOfDay().toInstant(ZoneOffset.UTC),
                    end.atStartOfDay().toInstant(ZoneOffset.UTC));
        }
        return from == null ? new Window(now.minus(Duration.ofDays(30)), now) : new Window(from, to);
    }

    public record Window(Instant from, Instant to) {}
}
