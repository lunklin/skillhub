package com.iflytek.skillhub.domain.governance.ingest;

import java.time.Instant;
import java.util.EnumSet;
import java.util.List;

import static com.iflytek.skillhub.domain.governance.ingest.RunEvent.Evidence.RUNTIME_OBSERVED;
import static com.iflytek.skillhub.domain.governance.ingest.RunEvent.Type.STARTED;

/** Reduces sequence-ordered accepted facts. Relationship validation is applied to the resulting graph. */
public record RunProjection(State state, Instant startedAt, Instant lastObservedAt, RunEvent.Evidence evidence) {
    public enum State {
        UNKNOWN, RUNNING, PAUSED, INCOMPLETE, PENDING_RECONCILIATION, SUCCEEDED, FAILED, CANCELLED, CONFLICT
    }

    public static RunProjection replay(List<RunEvent> events) {
        var evidence = RunEvent.Evidence.SELF_REPORTED;
        Instant startedAt = null;
        Instant lastObservedAt = null;
        State state = State.UNKNOWN;
        boolean ambiguous = false;
        boolean ambiguousStart = false;
        EnumSet<RunEvent.Type> terminalClaims = EnumSet.noneOf(RunEvent.Type.class);

        for (RunEvent event : events) {
            if (event.evidence().permits(evidence)) {
                evidence = event.evidence();
            }
            if (event.evidence() != RUNTIME_OBSERVED) {
                continue;
            }
            Instant occurred = event.occurredAt();
            if (startedAt == null && event.eventType() == STARTED && !ambiguous) {
                startedAt = occurred;
                lastObservedAt = occurred;
                state = State.RUNNING;
                continue;
            }
            if (event.eventType() == STARTED) {
                if (!occurred.equals(startedAt) || !terminalClaims.isEmpty()) {
                    ambiguousStart = true;
                }
                continue;
            }
            if (startedAt == null || occurred.isBefore(lastObservedAt)) {
                ambiguous = true;
                continue;
            }
            if (event.eventType().terminal()) {
                terminalClaims.add(event.eventType());
                state = State.valueOf(event.eventType().name());
                // Later terminal statements are compared to the same pre-terminal timeline.
                continue;
            }
            if (terminalClaims.isEmpty() && event.eventType() == RunEvent.Type.PAUSED && state == State.RUNNING) {
                state = State.PAUSED;
            } else if (terminalClaims.isEmpty() && event.eventType() == RunEvent.Type.RESUMED && state == State.PAUSED) {
                state = State.RUNNING;
            } else {
                ambiguous = true;
                continue;
            }
            lastObservedAt = occurred;
        }

        if (ambiguous || ambiguousStart) {
            return new RunProjection(State.PENDING_RECONCILIATION,
                    ambiguousStart ? null : startedAt, lastObservedAt, evidence);
        }
        if (terminalClaims.size() > 1) {
            state = State.CONFLICT;
        }
        return new RunProjection(state, startedAt, lastObservedAt, evidence);
    }
}
