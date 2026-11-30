package com.iflytek.skillhub.domain.governance.ingest;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static com.iflytek.skillhub.domain.governance.ingest.RunEvent.Evidence.*;
import static com.iflytek.skillhub.domain.governance.ingest.RunEvent.Type.*;
import static org.assertj.core.api.Assertions.assertThat;

class RunProjectionTest {
    private static final Instant START = Instant.parse("2026-11-30T02:10:00Z");

    @Test
    void reportedFactsWithoutTrustedStartStayOutOfExecutionCounts() {
        var projection = RunProjection.replay(List.of(event(1, STARTED, ADAPTER_REPORTED),
                event(2, SUCCEEDED, SELF_REPORTED)));
        assertThat(projection.state()).isEqualTo(RunProjection.State.UNKNOWN);
        assertThat(projection.evidence()).isEqualTo(ADAPTER_REPORTED);
        assertThat(projection.startedAt()).isNull();
    }

    @Test
    void terminalBeforeStartCanReconcileAndIncompatibleTerminalsConflict() {
        var started = event(1, STARTED, RUNTIME_OBSERVED);
        var finished = event(2, SUCCEEDED, RUNTIME_OBSERVED);
        var failed = event(3, FAILED, RUNTIME_OBSERVED);
        assertThat(RunProjection.replay(List.of(finished)).state()).isEqualTo(RunProjection.State.PENDING_RECONCILIATION);
        assertThat(RunProjection.replay(List.of(started, finished)).state()).isEqualTo(RunProjection.State.SUCCEEDED);
        var conflict = RunProjection.replay(List.of(started, finished, failed));
        assertThat(conflict.state()).isEqualTo(RunProjection.State.CONFLICT);
        assertThat(conflict.startedAt()).isEqualTo(started.occurredAt());
    }

    @Test
    void pauseResumeCancellationAndContradictoryStartProduceDistinctStates() {
        var started = event(1, STARTED, RUNTIME_OBSERVED);
        var paused = event(2, PAUSED, RUNTIME_OBSERVED);
        var resumed = event(3, RESUMED, RUNTIME_OBSERVED);
        var cancelled = event(4, CANCELLED, RUNTIME_OBSERVED);
        assertThat(RunProjection.replay(List.of(started, paused)).state()).isEqualTo(RunProjection.State.PAUSED);
        assertThat(RunProjection.replay(List.of(started, paused, resumed)).state()).isEqualTo(RunProjection.State.RUNNING);
        assertThat(RunProjection.replay(List.of(started, paused, resumed, cancelled)).state())
                .isEqualTo(RunProjection.State.CANCELLED);
        assertThat(RunProjection.replay(List.of(started, event(2, STARTED, RUNTIME_OBSERVED))).state())
                .isEqualTo(RunProjection.State.PENDING_RECONCILIATION);
    }

    private static RunEvent event(long sequence, RunEvent.Type type, RunEvent.Evidence evidence) {
        return new RunEvent(1, "fixture-" + sequence, "test-run", sequence, type, START.plusSeconds(sequence),
                "1.0.0", new RunEvent.VersionRef(new RunEvent.AssetRef("fixture", RunEvent.AssetType.SKILL, "101"), "201"),
                "fixture", "1.0.0", evidence, null, null, null, null, null, null, null, null, null);
    }
}
