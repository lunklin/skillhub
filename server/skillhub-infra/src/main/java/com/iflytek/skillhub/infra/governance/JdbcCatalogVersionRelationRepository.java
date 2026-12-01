package com.iflytek.skillhub.infra.governance;

import static com.iflytek.skillhub.domain.governance.CatalogAsset.*;
import static com.iflytek.skillhub.domain.governance.CatalogVersionRelations.*;

import com.iflytek.skillhub.domain.governance.CatalogVersionRelationRepository;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** PostgreSQL persistence for fixed edges and serialized changes to the approved graph. */
@Repository
public class JdbcCatalogVersionRelationRepository implements CatalogVersionRelationRepository {
    private static final long GRAPH_LOCK = 0x534B48474F564752L;
    private static final String FROM = "(registry_id, from_type, from_id, from_version_id) = (?, ?, ?, ?)";
    private static final String VERSION = "(registry_id, asset_type, stable_id, immutable_version_id) = (?, ?, ?, ?)";
    private final JdbcTemplate jdbc;

    public JdbcCatalogVersionRelationRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void lockExecutionGraph() {
        jdbc.execute("SET LOCAL lock_timeout = '5s'");
        jdbc.query("SELECT pg_advisory_xact_lock(?)", rs -> {}, GRAPH_LOCK);
    }

    @Override
    public List<Edge> outgoing(VersionRef ref) {
        return outgoing(ref, "");
    }

    @Override
    public List<Edge> approvedExecutionEdges(VersionRef ref) {
        return outgoing(ref, """
                 AND kind IN ('entry','invokes','requires','uses_tool')
                 AND EXISTS (SELECT 1 FROM governance_asset_version v
                     WHERE (v.registry_id, v.asset_type, v.stable_id, v.immutable_version_id) =
                         (e.registry_id, e.from_type, e.from_id, e.from_version_id)
                       AND v.governance_state = 'approved')
                """);
    }

    private List<Edge> outgoing(VersionRef ref, String filter) {
        return jdbc.query("""
                SELECT to_type, to_id, to_version_id, kind, required, role, step_id, display_snapshot
                FROM governance_asset_version_edge e WHERE
                """ + FROM + filter + " ORDER BY position", (rs, index) -> new Edge(ref,
                new VersionRef(new AssetRef(ref.assetRef().registryId(), Type.valueOf(rs.getString("to_type")),
                        rs.getString("to_id")), rs.getString("to_version_id")),
                Kind.fromWire(rs.getString("kind")), rs.getBoolean("required"), rs.getString("role"),
                rs.getString("step_id"), rs.getString("display_snapshot")), key(ref));
    }

    @Override
    public void insertEdges(VersionRef ref, List<Edge> edges) {
        insertEdges(ref, edges, 0);
    }

    @Override
    public void updateEdges(VersionRef ref, List<Edge> removed, List<Edge> added) {
        for (Edge edge : removed) {
            jdbc.update("DELETE FROM governance_asset_version_edge WHERE " + FROM + """
                    AND (to_type, to_id, to_version_id, kind, required, role) = (?, ?, ?, ?, ?, ?)
                    AND step_id IS NOT DISTINCT FROM ? AND display_snapshot IS NOT DISTINCT FROM ?
                    """, ref.assetRef().registryId(), ref.assetRef().assetType().name(),
                    ref.assetRef().stableId(), ref.immutableVersionId(), edge.to().assetRef().assetType().name(),
                    edge.to().assetRef().stableId(), edge.to().immutableVersionId(), edge.kind().wireValue(),
                    edge.required(), edge.role(), edge.stepId(), edge.displaySnapshot());
        }
        if (!added.isEmpty()) {
            int next = jdbc.queryForObject("SELECT COALESCE(MAX(position) + 1, 0) "
                    + "FROM governance_asset_version_edge WHERE " + FROM, Integer.class, key(ref));
            insertEdges(ref, added, next);
        }
    }

    private void insertEdges(VersionRef ref, List<Edge> edges, int start) {
        if (!edges.isEmpty()) {
            var rows = new java.util.ArrayList<Object[]>(edges.size());
            for (int position = 0; position < edges.size(); position++) {
                Edge edge = edges.get(position);
                rows.add(new Object[]{ref.assetRef().registryId(), ref.assetRef().assetType().name(),
                        ref.assetRef().stableId(), ref.immutableVersionId(), start + position,
                        edge.to().assetRef().assetType().name(), edge.to().assetRef().stableId(),
                        edge.to().immutableVersionId(), edge.kind().wireValue(), edge.required(), edge.role(),
                        edge.stepId(), edge.displaySnapshot()});
            }
            jdbc.batchUpdate("""
                    INSERT INTO governance_asset_version_edge
                      (registry_id, from_type, from_id, from_version_id, position, to_type, to_id, to_version_id,
                       kind, required, role, step_id, display_snapshot)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, rows);
        }
    }

    @Override
    public boolean transition(VersionRef ref, long expectedRevision, State from, State to) {
        return jdbc.update("""
                UPDATE governance_asset_version SET governance_state = ?, revision = revision + 1 WHERE
                """ + VERSION + " AND governance_state = ? AND revision = ?",
                to.name(), ref.assetRef().registryId(), ref.assetRef().assetType().name(), ref.assetRef().stableId(),
                ref.immutableVersionId(), from.name(), expectedRevision) == 1;
    }

    @Override
    public void setApproval(VersionRef ref) {
        jdbc.update("""
                UPDATE governance_asset SET approved_version_id = ?
                WHERE (registry_id, asset_type, stable_id) = (?, ?, ?)
                """, ref.immutableVersionId(), ref.assetRef().registryId(), ref.assetRef().assetType().name(),
                ref.assetRef().stableId());
    }

    @Override
    public void clearApproval(VersionRef ref) {
        jdbc.update("UPDATE governance_asset SET approved_version_id = NULL WHERE " +
                VERSION.replace("immutable_version_id", "approved_version_id"), key(ref));
    }

    private Object[] key(VersionRef version) {
        AssetRef ref = version.assetRef();
        return new Object[]{ref.registryId(), ref.assetType().name(), ref.stableId(), version.immutableVersionId()};
    }
}
