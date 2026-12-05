package com.iflytek.skillhub.metrics;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.ToDoubleFunction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;

/** A read-only SQL aggregate of the durable queue, sampled independently of scrapes and delivery. */
@Component
public class NotificationEmailQueueMetrics {
    private static final Logger log = LoggerFactory.getLogger(NotificationEmailQueueMetrics.class);
    private static final String PREFIX = "skillhub.notification.email.queue.";
    private static final int QUERY_TIMEOUT_SECONDS = 2;
    private static final int NETWORK_TIMEOUT_MILLIS = 5000;
    private static final List<String> STATES = List.of(
            "PENDING", "PREPARING", "CLAIMED", "SENDING", "RETRY", "FAILED", "UNKNOWN");
    private static final String SAMPLE_SQL = """
            SELECT status, count(*) AS batches, count(ready_at) AS ready,
                   min(ready_at) AS oldest_ready_at,
                   count(*) FILTER (WHERE status = 'FAILED' AND result_code = 'RETRY_WINDOW_EXPIRED') AS exhausted
            FROM (
                SELECT status, result_code,
                       CASE WHEN status IN ('PENDING', 'PREPARING', 'RETRY')
                              AND due_at <= sample_time AND next_attempt_at <= sample_time
                              AND (retry_deadline IS NULL OR retry_deadline > sample_time)
                            THEN greatest(due_at, next_attempt_at)
                       END AS ready_at
                FROM notification_email_delivery
                CROSS JOIN (SELECT CAST(? AS timestamptz) AS sample_time) cutoff
                WHERE status IN ('PENDING', 'PREPARING', 'CLAIMED', 'SENDING', 'RETRY', 'FAILED', 'UNKNOWN')
                  AND merged_into_id IS NULL AND purge_started_at IS NULL
            ) batches
            GROUP BY status
            """;

    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final ThreadPoolTaskExecutor executor;
    private volatile Sample sample = new Sample(null, false);

    public NotificationEmailQueueMetrics(JdbcTemplate jdbc, Clock clock, MeterRegistry registry,
            @Qualifier("notificationEmailMetricsExecutor") ThreadPoolTaskExecutor executor) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.executor = executor;
        for (String state : STATES) {
            Gauge.builder(PREFIX + "batches", this,
                            metrics -> metrics.value(snapshot -> snapshot.batches().getOrDefault(state, 0L)))
                    .description("Retained independent notification email batches by persisted state")
                    .tag("state", state.toLowerCase(Locale.ROOT))
                    .register(registry);
        }
        register(registry, "ready", "Batches with delivery and retry times due within their retry window",
                metrics -> metrics.value(Snapshot::ready));
        register(registry, "oldest.ready.seconds", "Seconds the oldest ready batch had been due at sampling time",
                metrics -> metrics.value(Snapshot::oldestReadySeconds));
        register(registry, "retry.exhausted", "Retained FAILED batches whose automatic retry window expired",
                metrics -> metrics.value(Snapshot::exhausted));
        register(registry, "sample.up", "1 when the last sample succeeded, otherwise 0",
                metrics -> metrics.sample.up() ? 1 : 0);
        register(registry, "sample.age.seconds", "Seconds since the last successful sample, or NaN before success",
                metrics -> metrics.value(snapshot -> elapsed(snapshot.sampledAt(), metrics.clock.instant())));
    }

    private void register(MeterRegistry registry, String suffix, String description,
            ToDoubleFunction<NotificationEmailQueueMetrics> measured) {
        Gauge.builder(PREFIX + suffix, this, measured).description(description).register(registry);
    }

    @Scheduled(fixedDelay = 60, timeUnit = TimeUnit.SECONDS)
    public void triggerSample() {
        try {
            executor.execute(this::refresh);
        } catch (RejectedExecutionException rejected) {
            // The single sampler is busy or shutting down. Never run database work on the caller.
        }
    }

    void refresh() {
        Instant now = clock.instant();
        Snapshot snapshot;
        try {
            snapshot = jdbc.execute((ConnectionCallback<Snapshot>) connection -> readSnapshot(connection, now));
        } catch (DataAccessException failure) {
            sample = new Sample(sample.snapshot(), false);
            // SQL error details can contain private data. The error type is enough for the sampler log.
            log.warn("Could not sample notification email queue: {}", failure.getClass().getSimpleName());
            return;
        }
        sample = new Sample(snapshot, true);
    }

    private Snapshot readSnapshot(Connection connection, Instant now) throws SQLException {
        int previousNetworkTimeout = connection.getNetworkTimeout();
        boolean limitRead = previousNetworkTimeout == 0 || previousNetworkTimeout > NETWORK_TIMEOUT_MILLIS;
        if (limitRead) {
            // PostgreSQL cancels a statement over a separate socket. A lost query response still needs a read timeout.
            connection.setNetworkTimeout(Runnable::run, NETWORK_TIMEOUT_MILLIS);
        }
        try (var statement = connection.prepareStatement(SAMPLE_SQL)) {
            statement.setTimestamp(1, Timestamp.from(now));
            statement.setQueryTimeout(QUERY_TIMEOUT_SECONDS);
            try (var rows = statement.executeQuery()) {
                Map<String, Long> counts = new HashMap<>();
                long ready = 0;
                long exhausted = 0;
                long oldestReadySeconds = 0;
                while (rows.next()) {
                    counts.put(rows.getString("status"), rows.getLong("batches"));
                    ready += rows.getLong("ready");
                    exhausted += rows.getLong("exhausted");
                    Timestamp oldest = rows.getTimestamp("oldest_ready_at");
                    if (oldest != null) {
                        oldestReadySeconds = Math.max(oldestReadySeconds, elapsed(oldest.toInstant(), now));
                    }
                }
                return new Snapshot(Map.copyOf(counts), ready, oldestReadySeconds, exhausted, now);
            }
        } finally {
            if (limitRead && !connection.isClosed()) {
                connection.setNetworkTimeout(Runnable::run, previousNetworkTimeout);
            }
        }
    }

    private double value(ToDoubleFunction<Snapshot> measured) {
        Snapshot snapshot = sample.snapshot();
        return snapshot == null ? Double.NaN : measured.applyAsDouble(snapshot);
    }

    private static long elapsed(Instant earlier, Instant now) {
        return Math.max(0, Duration.between(earlier, now).toSeconds());
    }

    private record Snapshot(Map<String, Long> batches, long ready, long oldestReadySeconds, long exhausted,
            Instant sampledAt) {}

    private record Sample(Snapshot snapshot, boolean up) {}
}
