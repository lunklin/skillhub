package com.iflytek.skillhub.service.governance.runs;

import com.iflytek.skillhub.domain.governance.CatalogAsset.AssetRef;
import com.iflytek.skillhub.domain.governance.CatalogAsset.Type;
import com.iflytek.skillhub.domain.governance.CatalogAsset.VersionRef;
import com.iflytek.skillhub.domain.governance.feedback.RunFeedback.Anchor;
import com.iflytek.skillhub.domain.governance.feedback.RunFeedback.RunRef;
import com.iflytek.skillhub.domain.governance.ingest.RunEvent;
import com.iflytek.skillhub.domain.governance.ingest.RunProjection.State;
import com.iflytek.skillhub.dto.GovernanceRunReadDtos.RunActor;
import com.iflytek.skillhub.dto.GovernanceRunReadDtos.TimelineEvent;
import org.springframework.jdbc.core.PreparedStatementCallback;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Consumer;

import static java.sql.Types.VARCHAR;

@Repository
public class RunReadQueryRepository {
    enum Access { OWN, DETAIL, AGGREGATE }

    // Namespace IDs come from the original authenticated binding. Slug equality checks that
    // the current namespace still matches that binding. The reconciler needs the whole source graph.
    private static final String SCOPED = """
            WITH scope AS MATERIALIZED (
                SELECT s.*, g.access, n.status AS namespace_status
                FROM governance_run_read_grant g
                JOIN governance_ingest_source s USING (registry_id, namespace_id)
                JOIN namespace n ON n.id = s.namespace_id AND n.slug = s.registered_namespace
                WHERE g.registry_id = :registry AND g.user_id = :actor
                  AND ((g.access = 'AGGREGATE') = :aggregate)
                  AND (:source IS NULL OR s.source_id = :source)
            )
            """;

    private static final String RUN_BINDINGS = """
            FROM scope s
            JOIN governance_run_projection p ON p.source_id = s.id AND p.namespace = s.registered_namespace
            %s
            LEFT JOIN user_account person ON p.actor_kind = 'person' AND person.id = p.actor_id
                AND person.status = 'ACTIVE' AND NOT person.system_account
            JOIN LATERAL (
                SELECT e.event->>'resolvedVersion' AS resolved_version
                FROM governance_run_event e
                WHERE e.source_id = p.source_id AND e.run_id = p.run_id AND e.classification = 'L1'
                ORDER BY e.sequence LIMIT 1
            ) identity ON TRUE
            WHERE (s.access <> 'OWN' OR person.id = :actor)
            """;

    private static final String RUNS = """
            SELECT s.registry_id, s.namespace_id, s.source_id AS public_source_id, p.*, identity.resolved_version,
                CASE WHEN p.actor_kind = 'service' THEN 'service'
                     WHEN person.id IS NOT NULL THEN 'person' ELSE 'unknown' END AS visible_kind,
                CASE WHEN p.actor_kind = 'service' OR person.id IS NOT NULL THEN p.actor_id END AS visible_actor,
                r.relationship_verified, r.state, r.work_eligible, r.asset_run_eligible
            """ + RUN_BINDINGS.formatted("""
            JOIN LATERAL governance_run_reconciled(s.id, :incompleteBefore) r ON p.run_id = r.run_id
            """);

    private final NamedParameterJdbcTemplate jdbc;

    public RunReadQueryRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    List<Access> grants(String registry, String actor) {
        return jdbc.query("""
                SELECT DISTINCT access FROM governance_run_read_grant
                WHERE registry_id = :registry AND user_id = :actor
                """, params(registry, actor), (rs, row) -> Access.valueOf(rs.getString(1)));
    }

    void visit(String registry, String actor, RunReadFilter filters, RunReadFilter.Window window,
               Instant incompleteBefore, boolean aggregate, Consumer<RunRow> consume) {
        var parameters = scope(registry, actor, filters.sourceId(), aggregate)
                .addValue("incompleteBefore", Timestamp.from(incompleteBefore))
                .addValue("from", boundary(window.from())).addValue("to", boundary(window.to()))
                .addValue("type", filters.assetType() == null ? null : filters.assetType().name().toUpperCase(Locale.ROOT), VARCHAR)
                .addValue("stableId", filters.stableId(), VARCHAR)
                .addValue("version", filters.immutableVersionId(), VARCHAR)
                .addValue("evidence", filters.evidence() == null ? null : filters.evidence().name(), VARCHAR)
                .addValue("state", filters.state() == null ? null : filters.state().name(), VARCHAR)
                .addValue("actorFilter", filters.actorId(), VARCHAR);
        // Stream the bounded interval. A consumer applies the current exact-version ACL before
        // any result contributes to a page or bucket. SQL ordering also covers omitted starts.
        jdbc.execute(SCOPED + RUNS + """
                  AND COALESCE(p.started_at, p.first_received_at) >= :from
                  AND COALESCE(p.started_at, p.first_received_at) < :to
                  AND (:type IS NULL OR p.asset_type = :type)
                  AND (:stableId IS NULL OR p.stable_id = :stableId)
                  AND (:version IS NULL OR p.immutable_version_id = :version)
                  AND (:evidence IS NULL OR p.evidence = :evidence)
                  AND (:state IS NULL OR r.state = :state)
                  AND (:actorFilter IS NULL OR (p.actor_kind = 'service' AND p.actor_id = :actorFilter)
                       OR person.id = :actorFilter)
                ORDER BY COALESCE(p.started_at, p.first_received_at) DESC,
                    s.source_id COLLATE "C", p.run_id COLLATE "C"
                """, parameters, (PreparedStatementCallback<Void>) statement -> {
            statement.setFetchSize(256);
            try (var rows = statement.executeQuery()) {
                while (rows.next()) {
                    consume.accept(run(rows));
                }
            }
            return null;
        });
    }

    Optional<RunRow> find(String registry, String actor, RunRef ref, Instant incompleteBefore) {
        return jdbc.query(SCOPED + RUNS + " AND p.run_id = :run",
                scope(registry, actor, ref.sourceId(), false).addValue("run", ref.runId())
                        .addValue("incompleteBefore", Timestamp.from(incompleteBefore)),
                (rs, row) -> run(rs)).stream().findFirst();
    }

    // The page query has already verified the ancestry. Fetch only ACL bindings for the referenced rows.
    List<RunReference> references(String registry, String actor, Collection<RunRef> refs) {
        if (refs.isEmpty()) {
            return List.of();
        }
        var keys = refs.stream().map(ref -> new Object[]{ref.sourceId(), ref.runId()}).toList();
        return jdbc.query(SCOPED + """
                SELECT s.registry_id, s.source_id AS public_source_id, p.run_id, p.asset_type, p.stable_id,
                    p.immutable_version_id, p.namespace, identity.resolved_version
                """ + RUN_BINDINGS.formatted("") + " AND (s.source_id, p.run_id) IN (:refs)",
                scope(registry, actor, null, false).addValue("refs", keys), (rs, row) -> reference(rs));
    }

    List<TimelineEvent> timeline(RunRow run) {
        return jdbc.query("""
                SELECT sequence, event->>'eventType' AS type, event->>'occurredAt' AS time,
                    event->>'evidence' AS evidence, event->>'errorCategory' AS error,
                    (event->>'durationMs')::bigint AS duration
                FROM governance_run_event WHERE source_id = :sourceKey AND run_id = :run AND classification = 'L1'
                ORDER BY sequence
                """, new MapSqlParameterSource("sourceKey", run.sourceKey()).addValue("run", run.ref().runId()),
                (rs, row) -> new TimelineEvent(rs.getLong("sequence"), enumValue(RunEvent.Type.class, rs.getString("type")),
                        Instant.parse(rs.getString("time")), enumValue(RunEvent.Evidence.class, rs.getString("evidence")),
                        enumValue(RunEvent.ErrorCategory.class, rs.getString("error")), rs.getObject("duration", Long.class)));
    }

    Optional<Long> namespaceId(String slug) {
        return jdbc.query("SELECT id FROM namespace WHERE slug = :slug",
                new MapSqlParameterSource("slug", slug), (rs, row) -> rs.getLong(1)).stream().findFirst();
    }

    List<SourceVersion> connectedVersions(String registry, String actor, RunReadFilter filter, Instant now) {
        return jdbc.query(SCOPED + """
                SELECT DISTINCT s.registered_namespace, v.ref->'assetRef'->>'assetType' AS type,
                    v.ref->'assetRef'->>'stableId' AS stable_id, v.ref->>'immutableVersionId' AS version
                FROM scope s CROSS JOIN LATERAL jsonb_array_elements(s.allowed_versions) v(ref)
                WHERE s.enabled AND s.namespace_status = 'ACTIVE' AND s.classification = 'L1' AND v.ref->'assetRef'->>'registryId' = :registry
                  AND EXISTS (SELECT 1 FROM governance_ingest_credential c
                              WHERE c.source_id = s.id AND c.revoked_at IS NULL AND c.expires_at > :now)
                  AND (:type IS NULL OR v.ref->'assetRef'->>'assetType' = :type)
                  AND (:stableId IS NULL OR v.ref->'assetRef'->>'stableId' = :stableId)
                  AND (:version IS NULL OR v.ref->>'immutableVersionId' = :version)
                """, scope(registry, actor, filter.sourceId(), false)
                .addValue("now", Timestamp.from(now))
                .addValue("type", filter.assetType() == null ? null : filter.assetType().name(), VARCHAR)
                .addValue("stableId", filter.stableId(), VARCHAR)
                .addValue("version", filter.immutableVersionId(), VARCHAR), (rs, row) -> new SourceVersion(
                        rs.getString(1), new VersionRef(new AssetRef(registry, Type.valueOf(rs.getString(2)), rs.getString(3)),
                                rs.getString(4))));
    }

    private RunReference reference(ResultSet rs) throws SQLException {
        var ref = new RunRef(rs.getString("public_source_id"), rs.getString("run_id"));
        var asset = new AssetRef(rs.getString("registry_id"),
                Type.valueOf(rs.getString("asset_type").toLowerCase(Locale.ROOT)), rs.getString("stable_id"));
        return new RunReference(ref, new VersionRef(asset, rs.getString("immutable_version_id")),
                rs.getString("namespace"), rs.getString("resolved_version"));
    }

    private RunRow run(ResultSet rs) throws SQLException {
        var binding = reference(rs);
        return new RunRow(rs.getLong("source_id"), rs.getLong("namespace_id"), binding.ref(), binding.version(),
                binding.namespace(), binding.resolvedVersion(),
                new RunActor(rs.getString("visible_kind"), rs.getString("visible_actor")),
                rs.getString("root_run_id"), rs.getString("parent_run_id"), rs.getBoolean("relationship_verified"),
                instant(rs, "started_at"), instant(rs, "first_received_at"),
                RunEvent.Evidence.valueOf(rs.getString("evidence")), State.valueOf(rs.getString("state")),
                rs.getBoolean("work_eligible"), rs.getBoolean("asset_run_eligible"));
    }

    private static MapSqlParameterSource params(String registry, String actor) {
        return new MapSqlParameterSource("registry", registry).addValue("actor", actor);
    }

    private static MapSqlParameterSource scope(String registry, String actor, String sourceId, boolean aggregate) {
        return params(registry, actor).addValue("source", sourceId, VARCHAR).addValue("aggregate", aggregate);
    }

    private static Instant instant(ResultSet rs, String key) throws SQLException {
        Timestamp timestamp = rs.getTimestamp(key);
        return timestamp == null ? null : timestamp.toInstant();
    }

    private static Timestamp boundary(Instant instant) {
        // PostgreSQL stores microseconds. Ceil both endpoints to preserve [from,to) at submicrosecond inputs.
        Instant floor = instant.truncatedTo(ChronoUnit.MICROS);
        return Timestamp.from(floor.equals(instant) ? floor : floor.plus(1, ChronoUnit.MICROS));
    }

    private static <E extends Enum<E>> E enumValue(Class<E> type, String value) {
        return value == null ? null : Enum.valueOf(type, value.toUpperCase(Locale.ROOT));
    }

    record SourceVersion(String namespace, VersionRef ref) {}
    record RunReference(RunRef ref, VersionRef version, String namespace, String resolvedVersion) {}

    record RunRow(long sourceKey, long namespaceId, RunRef ref, VersionRef version, String namespace, String resolvedVersion,
                  RunActor actor, String rootId, String parentId, boolean relationshipVerified,
                  Instant startedAt, Instant firstReceivedAt, RunEvent.Evidence evidence, State state,
                  boolean workEligible, boolean assetEligible) {
        Anchor anchor() {
            return new Anchor(namespaceId, version, ref);
        }
    }
}
