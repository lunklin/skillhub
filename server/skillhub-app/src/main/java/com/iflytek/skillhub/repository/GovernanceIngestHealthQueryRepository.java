package com.iflytek.skillhub.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/** Source-scoped aggregates for an already authorized operator. */
@Repository
public class GovernanceIngestHealthQueryRepository {
    private final JdbcTemplate jdbc;

    public GovernanceIngestHealthQueryRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Health health(long sourceKey, Instant incompleteBefore) {
        var receipts = jdbc.queryForObject("""
                SELECT count(*) AS accepted, max(received_at) AS last_received_at
                FROM governance_run_event WHERE source_id = ?
                """, (rs, row) -> {
            Timestamp last = rs.getTimestamp("last_received_at");
            return new Receipts(rs.getLong("accepted"), last == null ? null : last.toInstant());
        }, sourceKey);

        var quality = new LinkedHashMap<String, Long>();
        jdbc.query("""
                SELECT category, total FROM governance_ingest_quality WHERE source_id = ? ORDER BY category
                """, rs -> {
            quality.put(rs.getString("category"), rs.getLong("total"));
        }, sourceKey);
        long replayed = quality.getOrDefault("REPLAYED", 0L);
        quality.remove("REPLAYED");

        return jdbc.queryForObject("""
                SELECT count(*) FILTER (WHERE state = 'PENDING_RECONCILIATION') AS pending,
                    count(*) FILTER (WHERE state = 'CONFLICT') AS terminal_conflicts,
                    count(*) FILTER (WHERE state = 'INCOMPLETE') AS incomplete
                FROM governance_run_reconciled(?, ?)
                """, (rs, row) -> new Health(receipts.accepted(), replayed, receipts.lastReceivedAt(),
                rs.getLong("pending"), rs.getLong("terminal_conflicts"), rs.getLong("incomplete"), Map.copyOf(quality)),
                sourceKey, Timestamp.from(incompleteBefore));
    }

    private record Receipts(long accepted, Instant lastReceivedAt) {}
    public record Health(long accepted, long replayed, Instant lastReceivedAt, long pendingReconciliation,
                         long terminalConflicts, long incomplete, Map<String, Long> rejectedByReason) {}
}
