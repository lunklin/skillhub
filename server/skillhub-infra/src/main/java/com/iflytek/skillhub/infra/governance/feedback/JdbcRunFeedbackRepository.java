package com.iflytek.skillhub.infra.governance.feedback;

import com.iflytek.skillhub.domain.governance.CatalogAsset.*;
import com.iflytek.skillhub.domain.governance.feedback.RunFeedback;
import com.iflytek.skillhub.domain.governance.feedback.RunFeedbackRepository;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static com.iflytek.skillhub.domain.governance.feedback.RunFeedback.*;

@Repository
public class JdbcRunFeedbackRepository implements RunFeedbackRepository {
    private static final String VISIBLE = """
            FROM governance_feedback f
            JOIN governance_feedback_policy p USING (registry_id, namespace_id)
            JOIN governance_feedback_grant g USING (registry_id, namespace_id)
            JOIN governance_feedback_summary_policy s USING (registry_id, namespace_id, category, summary)
            WHERE f.registry_id = :registry AND f.namespace_id = :namespace
              AND f.asset_type = :type AND f.stable_id = :asset AND f.immutable_version_id = :version
              AND f.source_id IS NOT DISTINCT FROM :source AND f.run_id IS NOT DISTINCT FROM :run
              AND g.user_id = :actor
              AND ((g.can_submit AND f.author_id = :actor) OR (g.can_handle AND f.assignee_id = :actor))
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public JdbcRunFeedbackRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<String> defaultAssignee(String registry, long namespaceId) {
        return jdbc.query("""
                SELECT default_assignee_id FROM governance_feedback_policy
                WHERE registry_id = :registry AND namespace_id = :namespace
                """, scope(registry, namespaceId), (rs, row) -> rs.getString(1)).stream().findFirst();
    }

    @Override
    public Optional<Grant> grant(String registry, long namespaceId, String userId) {
        return jdbc.query("""
                SELECT can_submit, can_handle FROM governance_feedback_grant
                WHERE registry_id = :registry AND namespace_id = :namespace AND user_id = :actor
                """, scope(registry, namespaceId).addValue("actor", userId),
                (rs, row) -> new Grant(rs.getBoolean(1), rs.getBoolean(2))).stream().findFirst();
    }

    @Override
    public boolean permitsSummary(String registry, long namespaceId, Category category, String summary) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM governance_feedback_summary_policy
                    WHERE registry_id = :registry AND namespace_id = :namespace
                      AND category = :category AND summary = :summary
                )
                """, scope(registry, namespaceId).addValue("category", category.name()).addValue("summary", summary),
                Boolean.class));
    }

    @Override
    public List<ApprovedSummary> approvedSummaries(String registry, long namespaceId) {
        return jdbc.query("""
                SELECT category, summary FROM governance_feedback_summary_policy
                WHERE registry_id = :registry AND namespace_id = :namespace
                ORDER BY category, summary
                """, scope(registry, namespaceId),
                (rs, row) -> new ApprovedSummary(Category.valueOf(rs.getString(1)), rs.getString(2)));
    }

    @Override
    public Optional<RunFeedback> find(String registry, long id) {
        return jdbc.query("""
                SELECT * FROM governance_feedback WHERE registry_id = :registry AND id = :id
                """, new MapSqlParameterSource("registry", registry).addValue("id", id),
                this::feedback).stream().findFirst();
    }

    @Override
    public List<RunFeedback> visible(Anchor anchor, String actor, int page, int size) {
        return jdbc.query("SELECT f.* " + VISIBLE + " ORDER BY f.id DESC LIMIT :size OFFSET :offset",
                target(anchor).addValue("actor", actor).addValue("size", size).addValue("offset", (long) page * size),
                this::feedback);
    }

    @Override
    public long countVisible(Anchor anchor, String actor) {
        return jdbc.queryForObject("SELECT count(*) " + VISIBLE, target(anchor).addValue("actor", actor), Long.class);
    }

    @Override
    public RunFeedback insert(Anchor anchor, String author, String assignee, Category category, Integer rating,
                              String summary, Instant now) {
        return jdbc.queryForObject("""
                INSERT INTO governance_feedback (registry_id, namespace_id, source_id, run_id, asset_type,
                    stable_id, immutable_version_id, author_id, assignee_id, category, rating, summary,
                    status, created_at, updated_at)
                VALUES (:registry, :namespace, :source, :run, :type, :asset, :version, :author, :assignee,
                    :category, :rating, :summary, 'open', :now, :now)
                RETURNING *
                """, target(anchor).addValue("author", author).addValue("assignee", assignee)
                .addValue("category", category.name()).addValue("rating", rating).addValue("summary", summary)
                .addValue("now", Timestamp.from(now)), this::feedback);
    }

    @Override
    public Optional<RunFeedback> update(RunFeedback current, String assignee, Status status,
                                        long expectedRevision, Instant now) {
        return jdbc.query("""
                UPDATE governance_feedback SET assignee_id = :assignee, status = :status,
                    revision = revision + 1, updated_at = :now
                WHERE registry_id = :registry AND id = :id AND revision = :revision
                RETURNING *
                """, new MapSqlParameterSource("registry", current.anchor().versionRef().assetRef().registryId())
                .addValue("id", current.id()).addValue("revision", expectedRevision)
                .addValue("assignee", assignee).addValue("status", status.name()).addValue("now", Timestamp.from(now)),
                this::feedback).stream().findFirst();
    }

    private RunFeedback feedback(ResultSet rs, int row) throws SQLException {
        var asset = new AssetRef(rs.getString("registry_id"), Type.valueOf(rs.getString("asset_type")),
                rs.getString("stable_id"));
        var version = new VersionRef(asset, rs.getString("immutable_version_id"));
        String runId = rs.getString("run_id");
        var anchor = new Anchor(rs.getLong("namespace_id"), version,
                runId == null ? null : new RunRef(rs.getString("source_id"), runId));
        return new RunFeedback(rs.getLong("id"), anchor, rs.getString("author_id"), rs.getString("assignee_id"),
                Category.valueOf(rs.getString("category")), rs.getObject("rating", Integer.class), rs.getString("summary"),
                Status.valueOf(rs.getString("status")), rs.getLong("revision"), rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("updated_at").toInstant());
    }

    private MapSqlParameterSource scope(String registry, long namespaceId) {
        return new MapSqlParameterSource("registry", registry).addValue("namespace", namespaceId);
    }

    private MapSqlParameterSource target(Anchor anchor) {
        var version = anchor.versionRef();
        var asset = version.assetRef();
        var run = anchor.runRef();
        return scope(asset.registryId(), anchor.namespaceId()).addValue("type", asset.assetType().name())
                .addValue("asset", asset.stableId()).addValue("version", version.immutableVersionId())
                .addValue("source", run == null ? null : run.sourceId(), java.sql.Types.VARCHAR)
                .addValue("run", run == null ? null : run.runId(), java.sql.Types.VARCHAR);
    }
}
