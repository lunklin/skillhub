package com.iflytek.skillhub.infra.jpa;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.iflytek.skillhub.domain.governance.ingest.GovernanceIngestRepository;
import com.iflytek.skillhub.domain.governance.ingest.GovernanceSource;
import com.iflytek.skillhub.domain.governance.ingest.GovernanceSource.Credential;
import com.iflytek.skillhub.domain.governance.ingest.RunEvent;
import com.iflytek.skillhub.domain.governance.ingest.RunProjection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Uses SQL for source-row locking, atomic rate slots, unique-key inserts and projection upserts. */
@Repository
public class JdbcGovernanceIngestRepository implements GovernanceIngestRepository {
    private static final String SOURCE_COLUMNS = """
            SELECT s.*, n.slug AS namespace, n.status = 'ACTIVE' AS namespace_active
            FROM governance_ingest_source s
            """;
    private static final String MANAGEMENT_JOIN = """
            JOIN namespace n ON n.id = s.namespace_id
            JOIN governance_source_operator g ON g.registry_id = s.registry_id AND g.namespace_id = n.id
            JOIN governance_source_assignment assignment ON assignment.source_id = s.id AND assignment.user_id = g.user_id
            JOIN user_account u ON u.id = g.user_id AND u.status = 'ACTIVE'
            WHERE s.registry_id = ? AND g.user_id = ?
            """;
    private static final TypeReference<List<RunEvent.VersionRef>> VERSIONS = new TypeReference<>() {};

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public JdbcGovernanceIngestRepository(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    @Override
    public Optional<Credential> currentCredential(long sourceKey) {
        return one("""
                SELECT * FROM governance_ingest_credential WHERE source_id = ? AND revoked_at IS NULL
                """, this::credential, sourceKey);
    }

    @Override
    public Optional<Credential> credentialByHash(String registryId, String tokenHash) {
        return one("""
                SELECT c.* FROM governance_ingest_credential c
                JOIN governance_ingest_source s ON s.id = c.source_id AND s.registry_id = ?
                WHERE c.token_hash = ?
                """, this::credential, registryId, tokenHash);
    }

    @Override
    public Optional<GovernanceSource> source(long id, boolean lock) {
        var query = SOURCE_COLUMNS + " LEFT JOIN namespace n ON n.id = s.namespace_id WHERE s.id = ?";
        return one(query + (lock ? " FOR NO KEY UPDATE OF s" : ""), this::source, id);
    }

    @Override
    public Optional<GovernanceSource> managedSource(String registryId, String sourceId, String operator, boolean lock) {
        String query = SOURCE_COLUMNS + MANAGEMENT_JOIN + " AND s.source_id = ?";
        return one(query + (lock ? " FOR NO KEY UPDATE OF s FOR SHARE OF g, u, assignment" : ""), this::source,
                registryId, operator, sourceId);
    }

    @Override
    public Optional<Delegation> delegation(String registryId, String namespace, String operator) {
        return one("""
                SELECT g.*, n.status = 'ACTIVE' AS namespace_active
                FROM governance_source_operator g
                JOIN namespace n ON n.id = g.namespace_id
                JOIN user_account u ON u.id = g.user_id AND u.status = 'ACTIVE'
                WHERE g.registry_id = ? AND n.slug = ? AND g.user_id = ?
                FOR SHARE OF g, u
                """, (rs, row) -> new Delegation(rs.getLong("namespace_id"), rs.getBoolean("namespace_active"),
                rs.getBoolean("l1_allowed"), RunEvent.Evidence.valueOf(rs.getString("max_evidence")),
                rs.getBoolean("supports_pause")), registryId, namespace, operator);
    }

    @Override
    public boolean hasDelegation(String registryId, String operator) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM governance_source_operator g
                    JOIN user_account u ON u.id = g.user_id AND u.status = 'ACTIVE'
                    WHERE g.registry_id = ? AND g.user_id = ?
                )
                """, Boolean.class, registryId, operator));
    }

    @Override
    public List<GovernanceSource> managedSources(String registryId, String operator, long offset, int limit) {
        return jdbc.query(SOURCE_COLUMNS + MANAGEMENT_JOIN + " ORDER BY s.source_id LIMIT ? OFFSET ?",
                this::source, registryId, operator, limit, offset);
    }

    @Override
    public long managedSourceCount(String registryId, String operator) {
        return jdbc.queryForObject("SELECT count(*) FROM governance_ingest_source s " + MANAGEMENT_JOIN,
                Long.class, registryId, operator);
    }

    @Override
    public Optional<Long> register(GovernanceSource source, String operator) {
        return one("""
                WITH registered AS (
                    INSERT INTO governance_ingest_source
                        (source_id, registry_id, namespace_id, registered_namespace, classification,
                         max_evidence, supports_pause, allowed_versions)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?::jsonb)
                    ON CONFLICT (registry_id, source_id) DO NOTHING RETURNING id
                )
                INSERT INTO governance_source_assignment (source_id, user_id)
                SELECT id, ? FROM registered
                RETURNING source_id
                """, (rs, row) -> rs.getLong(1), source.sourceId(), source.registryId(), source.namespaceId(),
                source.namespace(), source.classification().name(), source.maxEvidence().name(), source.supportsPause(),
                json(source.versions()), operator);
    }

    @Override
    public void setEnabled(long sourceKey, boolean enabled) {
        jdbc.update("UPDATE governance_ingest_source SET enabled = ? WHERE id = ?", enabled, sourceKey);
    }

    @Override
    public void rotateCredential(Credential replacement, String hash, Instant now) {
        jdbc.update("""
                UPDATE governance_ingest_credential SET revoked_at = ? WHERE source_id = ? AND revoked_at IS NULL
                """, timestamp(now), replacement.sourceKey());
        jdbc.update("""
                INSERT INTO governance_ingest_credential (credential_id, source_id, token_hash, expires_at)
                VALUES (?, ?, ?, ?)
                """, UUID.fromString(replacement.credentialId()), replacement.sourceKey(), hash,
                timestamp(replacement.expiresAt()));
    }

    @Override
    public Optional<Credential> revokeCredential(long sourceKey, String credentialId, Instant now) {
        return one("""
                UPDATE governance_ingest_credential SET revoked_at = COALESCE(revoked_at, ?)
                WHERE source_id = ? AND credential_id = ? RETURNING *
                """, this::credential, timestamp(now), sourceKey, UUID.fromString(credentialId));
    }

    @Override
    public boolean takeRateSlot(long sourceKey, int perMinute) {
        return !jdbc.query("""
                INSERT INTO governance_ingest_rate AS rate (source_id, window_start, used)
                VALUES (?, date_trunc('minute', statement_timestamp()), 1)
                ON CONFLICT (source_id) DO UPDATE SET
                    used = CASE WHEN rate.window_start < EXCLUDED.window_start THEN 1 ELSE rate.used + 1 END,
                    window_start = greatest(rate.window_start, EXCLUDED.window_start)
                WHERE rate.window_start < EXCLUDED.window_start OR rate.used < ?
                RETURNING used
                """, (rs, row) -> rs.getInt(1), sourceKey, perMinute).isEmpty();
    }

    @Override
    public Optional<AcceptedEvent> acceptedEvent(long sourceKey, String eventId) {
        return one("""
                SELECT e.*, s.source_id AS public_source_id
                FROM governance_run_event e JOIN governance_ingest_source s ON s.id = e.source_id
                WHERE e.source_id = ? AND e.event_id = ?
                """, (rs, row) -> new AcceptedEvent(
                new Receipt(1, rs.getString("receipt_id"), rs.getString("public_source_id"),
                        rs.getString("event_id"), rs.getString("run_id"), rs.getLong("sequence"), instant(rs, "received_at")),
                event(rs), rs.getString("content_hash"), actor(rs),
                GovernanceSource.Classification.valueOf(rs.getString("classification"))), sourceKey, eventId);
    }

    @Override
    public List<RunEvent> runEvents(long sourceKey, String runId) {
        return jdbc.query("""
                SELECT event FROM governance_run_event WHERE source_id = ? AND run_id = ? ORDER BY sequence
                """, (rs, row) -> event(rs), sourceKey, runId);
    }

    @Override
    public Optional<RunLink> runLink(long sourceKey, String runId) {
        return one("""
                SELECT event->>'namespace', event->>'rootRunId', event->>'parentRunId', actor_kind, actor_id
                FROM governance_run_event WHERE source_id = ? AND run_id = ?
                ORDER BY sequence LIMIT 1
                """, (rs, row) -> new RunLink(rs.getString(1), rs.getString(2), rs.getString(3), actor(rs)), sourceKey, runId);
    }

    @Override
    public boolean append(long sourceKey, AcceptedEvent entry, String requestId) {
        Receipt receipt = entry.receipt();
        return jdbc.update("""
                INSERT INTO governance_run_event
                    (source_id, event_id, run_id, sequence, receipt_id, received_at, content_hash,
                     actor_kind, actor_id, classification, request_id, event)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb)
                ON CONFLICT DO NOTHING
                """,
                sourceKey, receipt.eventId(), receipt.runId(), receipt.sequence(), UUID.fromString(receipt.receiptId()),
                timestamp(receipt.receivedAt()), entry.contentHash(), entry.actor().kind(), entry.actor().id(), entry.classification().name(),
                requestId, json(entry.event())) == 1;
    }

    @Override
    public void project(long sourceKey, RunEvent event, RunProjection projection) {
        var asset = event.versionRef().assetRef();
        jdbc.update("""
                INSERT INTO governance_run_projection
                    (source_id, run_id, namespace, root_run_id, parent_run_id, asset_type, stable_id, immutable_version_id,
                     actor_kind, actor_id, first_received_at, started_at, last_observed_at, local_state, evidence)
                SELECT source_id, run_id, ?, ?, ?, ?, ?, ?, actor_kind, actor_id,
                    min(received_at) OVER (), ?, ?, ?, ?
                FROM governance_run_event WHERE source_id = ? AND run_id = ?
                ORDER BY sequence LIMIT 1
                ON CONFLICT (source_id, run_id) DO UPDATE SET
                    namespace = EXCLUDED.namespace, root_run_id = EXCLUDED.root_run_id,
                    parent_run_id = EXCLUDED.parent_run_id, asset_type = EXCLUDED.asset_type,
                    stable_id = EXCLUDED.stable_id, immutable_version_id = EXCLUDED.immutable_version_id,
                    actor_kind = EXCLUDED.actor_kind, actor_id = EXCLUDED.actor_id,
                    first_received_at = EXCLUDED.first_received_at, started_at = EXCLUDED.started_at,
                    last_observed_at = EXCLUDED.last_observed_at, local_state = EXCLUDED.local_state,
                    evidence = EXCLUDED.evidence
                """, event.namespace(), event.rootRunId(), event.parentRunId(), asset.assetType().name(),
                asset.stableId(), event.versionRef().immutableVersionId(), timestamp(projection.startedAt()),
                timestamp(projection.lastObservedAt()), projection.state().name(), projection.evidence().name(),
                sourceKey, event.runId());
    }

    @Override
    public void count(long sourceKey, String category) {
        jdbc.update("""
                INSERT INTO governance_ingest_quality AS quality (source_id, category, total)
                VALUES (?, ?, 1)
                ON CONFLICT (source_id, category) DO UPDATE SET total = quality.total + 1
                """, sourceKey, category);
    }

    private GovernanceSource source(ResultSet rs, int row) throws SQLException {
        String namespace = rs.getString("namespace");
        try {
            return new GovernanceSource(rs.getLong("id"), rs.getString("source_id"), rs.getString("registry_id"),
                    rs.getLong("namespace_id"), namespace == null ? rs.getString("registered_namespace") : namespace,
                    rs.getBoolean("namespace_active"), rs.getBoolean("enabled"),
                    GovernanceSource.Classification.valueOf(rs.getString("classification")),
                    RunEvent.Evidence.valueOf(rs.getString("max_evidence")), rs.getBoolean("supports_pause"),
                    List.copyOf(mapper.readValue(rs.getString("allowed_versions"), VERSIONS)));
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Invalid stored governance source policy");
        }
    }

    private static Actor actor(ResultSet rs) throws SQLException {
        return new Actor(rs.getString("actor_kind"), rs.getString("actor_id"));
    }

    private Credential credential(ResultSet rs, int row) throws SQLException {
        return new Credential(rs.getLong("source_id"), rs.getString("credential_id"),
                instant(rs, "expires_at"), instant(rs, "revoked_at"));
    }

    private RunEvent event(ResultSet rs) throws SQLException {
        try {
            return mapper.readValue(rs.getString("event"), RunEvent.class);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Invalid stored governance event");
        }
    }

    private String json(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Unable to serialize governance data");
        }
    }

    private <T> Optional<T> one(String sql, RowMapper<T> rowMapper, Object... args) {
        return jdbc.query(sql, rowMapper, args).stream().findFirst();
    }

    private static Timestamp timestamp(Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }
}
