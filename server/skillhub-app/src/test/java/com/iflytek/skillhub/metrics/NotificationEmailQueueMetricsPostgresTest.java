package com.iflytek.skillhub.metrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.iflytek.skillhub.config.NotificationEmailExecutorConfig;
import com.iflytek.skillhub.support.PostgresTestImage;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.task.support.ContextPropagatingTaskDecorator;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
class NotificationEmailQueueMetricsPostgresTest {
    private static final String PREFIX = "skillhub.notification.email.queue.";
    private static final Instant NOW = Instant.parse("2026-12-05T09:00:00Z");
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(PostgresTestImage.name());

    private static JdbcTemplate jdbc;
    private static TransactionTemplate transaction;
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final Clock clock = mock(Clock.class);
    private final ThreadPoolTaskExecutor executor = new NotificationEmailExecutorConfig()
            .notificationEmailMetricsExecutor(new ContextPropagatingTaskDecorator());
    private NotificationEmailQueueMetrics metrics;

    @BeforeAll
    static void createQueue() {
        var source = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        jdbc = new JdbcTemplate(source);
        transaction = new TransactionTemplate(new DataSourceTransactionManager(source));
        new ResourceDatabasePopulator(new ClassPathResource("db/migration/V121__notification_email_delivery.sql"))
                .execute(source);
    }

    @BeforeEach
    void createSampler() {
        jdbc.execute("TRUNCATE notification_email_item, notification_email_delivery RESTART IDENTITY");
        when(clock.instant()).thenReturn(NOW);
        executor.initialize();
        metrics = new NotificationEmailQueueMetrics(jdbc, clock, registry, executor);
    }

    @AfterEach
    void closeSampler() {
        executor.shutdown();
        registry.close();
    }

    @Test
    void distinguishesReadyWaitingInFlightAndRetainedFailuresWithoutCountingMergedSources() {
        insert("PENDING", -300, -120, null, null);
        insert("PENDING", 600, -3600, null, null);
        insert("PREPARING", 0, 0, null, null);
        insert("CLAIMED", -650, -650, null, null);
        insert("SENDING", -700, -700, null, null);
        insert("RETRY", -900, -45, NOW.plusSeconds(60), "TEMPORARY_FAILURE");
        insert("RETRY", -910, 30, NOW.plusSeconds(60), "TEMPORARY_FAILURE");
        insert("RETRY", -950, -950, NOW, "TEMPORARY_FAILURE");
        insert("FAILED", -10, -10, null, "PERMANENT_FAILURE");
        insert("FAILED", -10, -10, null, "RETRY_WINDOW_EXPIRED");
        long purging = insert("FAILED", -10, -10, null, "RETRY_WINDOW_EXPIRED");
        jdbc.update("UPDATE notification_email_delivery SET purge_started_at = ? WHERE id = ?",
                Timestamp.from(NOW), purging);
        long root = insert("UNKNOWN", -5, -5, null, "LEASE_EXPIRED_AFTER_AUTHORIZATION");
        long merged = insert("MERGED", -3600, -3600, null, null);
        jdbc.update("UPDATE notification_email_delivery SET merged_into_id = ? WHERE id = ?", root, merged);
        insert("SENT", -10, -10, null, null);
        insert("SUPPRESSED", -10, -10, null, null);

        assertThat(gauge("sample.up")).isZero();
        assertThat(gauge("ready")).isNaN();
        assertThat(gauge("sample.age.seconds")).isNaN();
        metrics.refresh();

        assertThat(gauge("sample.up")).isEqualTo(1);
        assertThat(gauge("sample.age.seconds")).isZero();
        assertThat(gauge("ready")).isEqualTo(3);
        assertThat(gauge("oldest.ready.seconds")).isEqualTo(120);
        assertThat(gauge("retry.exhausted")).isEqualTo(1);
        assertThat(batches("pending")).isEqualTo(2);
        assertThat(batches("preparing")).isEqualTo(1);
        assertThat(batches("claimed")).isEqualTo(1);
        assertThat(batches("sending")).isEqualTo(1);
        assertThat(batches("retry")).isEqualTo(3);
        assertThat(batches("failed")).isEqualTo(2);
        assertThat(batches("unknown")).isEqualTo(1);
        assertThat(registry.find(PREFIX + "batches").gauges()).hasSize(7).allSatisfy(gauge ->
                assertThat(gauge.getId().getTags()).singleElement()
                        .satisfies(tag -> assertThat(tag.getKey()).isEqualTo("state")));
    }

    @Test
    void keepsServingLastSnapshotWhenDatabaseTimesOutAndRefreshesAfterRecovery() {
        long batch = insert("PENDING", -40, -40, null, null);
        metrics.refresh();
        when(clock.instant()).thenReturn(NOW.plusSeconds(60));
        transaction.executeWithoutResult(status -> {
            jdbc.execute("LOCK TABLE notification_email_delivery IN ACCESS EXCLUSIVE MODE");
            jdbc.update("UPDATE notification_email_delivery SET status = 'FAILED' WHERE id = ?", batch);

            assertTimeoutPreemptively(Duration.ofSeconds(1), () -> {
                metrics.triggerSample();
                assertThat(gauge("ready")).isEqualTo(1);
                assertThat(gauge("oldest.ready.seconds")).isEqualTo(40);
            });
            await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                    assertThat(gauge("sample.up")).isZero());
            assertThat(gauge("ready")).isEqualTo(1);
            assertThat(gauge("sample.age.seconds")).isEqualTo(60);
        });

        await().atMost(Duration.ofSeconds(10)).until(() -> {
            metrics.triggerSample();
            return gauge("sample.up") == 1;
        });
        assertThat(gauge("sample.age.seconds")).isZero();
        assertThat(gauge("ready")).isZero();
        assertThat(gauge("oldest.ready.seconds")).isZero();
        assertThat(batches("pending")).isZero();
        assertThat(batches("failed")).isEqualTo(1);
    }

    @Test
    void recoversWithoutRestartWhenAnInFlightDatabaseResponseIsLost() throws Exception {
        long batch = insert("PENDING", -40, -40, null, null);
        try (var relay = new ResponseDroppingRelay()) {
            var config = new HikariConfig();
            config.setJdbcUrl("jdbc:postgresql://127.0.0.1:" + relay.listener.getLocalPort()
                    + "/" + POSTGRES.getDatabaseName() + "?sslmode=disable");
            config.setUsername(POSTGRES.getUsername());
            config.setPassword(POSTGRES.getPassword());
            config.setMaximumPoolSize(1);
            try (var pool = new HikariDataSource(config)) {
                registry.clear();
                metrics = new NotificationEmailQueueMetrics(new JdbcTemplate(pool), clock, registry, executor);
                metrics.refresh();
                assertThat(gauge("sample.up")).isEqualTo(1);
                assertThat(gauge("ready")).isEqualTo(1);
                try (var connection = pool.getConnection()) {
                    assertThat(connection.getNetworkTimeout()).isZero();
                }

                when(clock.instant()).thenReturn(NOW.plusSeconds(60));
                relay.dropNextQuery.set(true);
                metrics.triggerSample();
                assertThat(relay.responseDropped.await(5, TimeUnit.SECONDS)).isTrue();
                jdbc.update("UPDATE notification_email_delivery SET status = 'FAILED' WHERE id = ?", batch);
                await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                        assertThat(gauge("sample.up")).isZero());
                assertThat(gauge("sample.age.seconds")).isEqualTo(60);
                assertThat(gauge("ready")).isEqualTo(1);
                assertThat(batches("failed")).isZero();

                // The client must discard the stalled connection itself. A later sample uses a fresh connection.
                await().atMost(Duration.ofSeconds(10)).until(() -> {
                    metrics.triggerSample();
                    return gauge("sample.up") == 1;
                });
                assertThat(gauge("sample.age.seconds")).isZero();
                assertThat(gauge("ready")).isZero();
                assertThat(batches("failed")).isEqualTo(1);
            }
        }
    }

    private long insert(String state, long dueSeconds, long nextSeconds, Instant deadline, String result) {
        return jdbc.queryForObject("""
                INSERT INTO notification_email_delivery (recipient_id, email_revision, kind, window_key, status,
                  due_at, next_attempt_at, retry_deadline, result_code, created_at)
                VALUES ('synthetic-recipient', 0, 'DIGEST', gen_random_uuid()::text, ?, ?, ?, ?, ?, ?)
                RETURNING id
                """, Long.class, state, Timestamp.from(NOW.plusSeconds(dueSeconds)),
                Timestamp.from(NOW.plusSeconds(nextSeconds)), deadline == null ? null : Timestamp.from(deadline),
                result, Timestamp.from(NOW.minusSeconds(7200)));
    }

    private double gauge(String name) {
        return registry.get(PREFIX + name).gauge().value();
    }

    private double batches(String state) {
        return registry.get(PREFIX + "batches").tag("state", state).gauge().value();
    }

    /** A loopback relay that silently discards replies on one established PostgreSQL connection. */
    private static final class ResponseDroppingRelay implements AutoCloseable {
        private static final String QUEUE_TABLE = "notification_email_delivery";
        private final ServerSocket listener = new ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"));
        private final AtomicBoolean dropNextQuery = new AtomicBoolean();
        private final CountDownLatch responseDropped = new CountDownLatch(1);

        private ResponseDroppingRelay() throws IOException {
            Thread.startVirtualThread(() -> {
                while (!listener.isClosed()) {
                    try {
                        Socket client = listener.accept();
                        try {
                            Socket server = new Socket(POSTGRES.getHost(), POSTGRES.getMappedPort(5432));
                            var dropReplies = new AtomicBoolean();
                            Thread.startVirtualThread(() -> forward(client, server, dropReplies, true));
                            Thread.startVirtualThread(() -> forward(server, client, dropReplies, false));
                        } catch (IOException failure) {
                            client.close();
                        }
                    } catch (IOException ignored) {
                        // Closing the listener ends the loop. A failed fixture connection fails the metric assertions.
                    }
                }
            });
        }

        private void forward(Socket from, Socket to, AtomicBoolean dropReplies, boolean request) {
            try (from; to) {
                var input = from.getInputStream();
                var output = to.getOutputStream();
                byte[] buffer = new byte[4096];
                String suffix = "";
                for (int size; (size = input.read(buffer)) != -1;) {
                    if (request && !dropReplies.get()) {
                        String wire = suffix + new String(buffer, 0, size, StandardCharsets.ISO_8859_1);
                        if (wire.contains(QUEUE_TABLE) && dropNextQuery.compareAndSet(true, false)) {
                            dropReplies.set(true);
                        }
                        suffix = wire.substring(Math.max(0, wire.length() - QUEUE_TABLE.length() + 1));
                    } else if (!request && dropReplies.get()) {
                        responseDropped.countDown();
                        continue;
                    }
                    output.write(buffer, 0, size);
                }
            } catch (IOException ignored) {
                // The JDBC timeout closes the client connection.
            }
        }

        @Override
        public void close() throws IOException {
            listener.close();
        }
    }
}
