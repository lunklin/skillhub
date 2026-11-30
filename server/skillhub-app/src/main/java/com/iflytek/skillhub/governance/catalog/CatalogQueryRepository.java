package com.iflytek.skillhub.governance.catalog;

import static com.iflytek.skillhub.domain.governance.CatalogAsset.*;
import static com.iflytek.skillhub.governance.catalog.CatalogDtos.*;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Live catalog projection. Typed keys prevent coordinate collisions. ACL is applied in the
 * database before grouping, paging, or returning an asset/version, and no native rows are copied.
 */
@Repository
public class CatalogQueryRepository {
    // Native visibility follows VisibilityChecker and the native version access rules without
    // a platform-role bypass. Namespace membership is read with the data in the same snapshot.
    private static final String SKILL_RIGHTS = """
            WITH skill_rights AS (
                SELECT s.*, n.slug AS namespace, n.status AS namespace_status, m.role,
                    (s.owner_id = :actor OR COALESCE(m.role IN ('OWNER','ADMIN'), FALSE)) AS manages
                FROM skill s
                JOIN namespace n ON n.id = s.namespace_id
                LEFT JOIN namespace_member m ON m.namespace_id = n.id AND m.user_id = :actor
                WHERE (n.status IN ('ACTIVE','FROZEN') OR (n.status = 'ARCHIVED' AND m.role IN ('OWNER','ADMIN','MEMBER')))
            ), visible_skill AS (
                SELECT s.* FROM skill_rights s
                WHERE (s.status = 'ACTIVE' OR s.manages)
                  AND CASE
                    WHEN s.hidden THEN s.manages
                    WHEN s.latest_version_id IS NULL THEN s.owner_id = :actor
                    WHEN s.visibility = 'PUBLIC' THEN TRUE
                    WHEN s.visibility = 'NAMESPACE_ONLY' THEN s.owner_id = :actor OR s.role IN ('OWNER','ADMIN','MEMBER')
                    WHEN s.visibility = 'PRIVATE' THEN s.manages
                    ELSE FALSE
                  END
            )
            """;

    private static final String SUITE_VERSION_ACL = """
            CASE
              WHEN v.status = 'PENDING_REVIEW' THEN
                   CASE WHEN rt.id IS NULL THEN m.role IN ('OWNER','ADMIN')
                        ELSE rt.namespace_id = n.id AND (rt.submitted_by = :actor OR
                            (n.type = 'TEAM' AND m.role IN ('OWNER','ADMIN')))
                   END
              WHEN v.status IN ('DRAFT','REJECTED') THEN
                   m.role IN ('OWNER','ADMIN') OR (m.role IN ('OWNER','ADMIN','MEMBER') AND s.created_by = :actor)
              WHEN v.status IN ('PUBLISHED','YANKED') THEN
                   CASE WHEN s.status <> 'ACTIVE' OR s.hidden THEN
                        m.role IN ('OWNER','ADMIN') OR (m.role IN ('OWNER','ADMIN','MEMBER') AND s.created_by = :actor)
                   ELSE CASE v.visibility
                      WHEN 'PUBLIC' THEN TRUE
                      WHEN 'NAMESPACE_ONLY' THEN m.role IN ('OWNER','ADMIN','MEMBER')
                      WHEN 'PRIVATE' THEN m.role IN ('OWNER','ADMIN') OR
                          (m.role IN ('OWNER','ADMIN','MEMBER') AND s.created_by = :actor)
                      ELSE FALSE END
                   END
              ELSE FALSE
            END
            """;

    private static final String SUITE_REVIEW_JOIN = """
            LEFT JOIN review_task rt ON rt.subject_type = 'SUITE_VERSION'
                 AND rt.subject_version_id = v.id AND rt.status = 'PENDING'
            """;

    private static final String ASSETS = SKILL_RIGHTS + """
            , visible_asset AS (
                SELECT 'skill' AS asset_type, CAST(s.id AS varchar) AS stable_id,
                    s.namespace, COALESCE(NULLIF(s.display_name, ''), s.slug) AS name,
                    CAST(NULL AS varchar) AS business_category, s.created_by AS creator_id,
                    o.id AS owner_id, CAST(NULL AS varchar) AS risk, s.visibility,
                    'native_registry' AS source_mode, :registry AS authority_id,
                    CAST(NULL AS varchar) AS approved_version_id, CAST(NULL AS varchar) AS external_asset_id,
                    'ungoverned' AS state, FALSE AS can_draft,
                    CASE WHEN s.owner_id = :actor OR (s.latest_version_id IS NOT NULL AND NOT s.hidden AND NOT EXISTS (
                        SELECT 1 FROM skill other
                        WHERE other.namespace_id = s.namespace_id AND other.slug = s.slug AND other.id <> s.id
                          AND (other.owner_id = :actor OR (other.latest_version_id IS NOT NULL AND NOT other.hidden))
                    )) THEN s.slug END AS native_slug,
                    CAST(NULL AS varchar) AS native_version
                FROM visible_skill s
                LEFT JOIN user_account o ON o.id = s.owner_id AND o.status = 'ACTIVE'
                UNION ALL
                SELECT 'suite', CAST(s.id AS varchar), n.slug, candidate.display_name, NULL, s.created_by,
                    o.id, NULL, candidate.visibility, 'native_registry', :registry, NULL, NULL,
                    'ungoverned', FALSE, s.slug, candidate.version
                FROM skill_suite s
                JOIN namespace n ON n.id = s.namespace_id
                LEFT JOIN namespace_member m ON m.namespace_id = n.id AND m.user_id = :actor
                LEFT JOIN user_account o ON o.id = s.created_by AND o.status = 'ACTIVE'
                JOIN LATERAL (
                    SELECT v.display_name, v.visibility, v.version
                    FROM skill_suite_version v
                    %s
                    WHERE v.suite_id = s.id AND (%s)
                    ORDER BY (v.id = s.latest_version_id) DESC NULLS LAST, v.created_at DESC, v.id DESC
                    LIMIT 1
                ) candidate ON TRUE
                WHERE n.status IN ('ACTIVE','FROZEN') OR (n.status = 'ARCHIVED' AND m.role IN ('OWNER','ADMIN','MEMBER'))
                UNION ALL
                SELECT a.asset_type, a.stable_id, n.slug, a.name, a.business_category, a.creator_id,
                    o.id, a.risk, a.visibility, a.source_mode, a.authority_id,
                    a.approved_version_id, a.external_asset_id,
                    COALESCE(approved.governance_state, recent.governance_state, 'draft'),
                    COALESCE(n.status = 'ACTIVE' AND (m.role IN ('OWNER','ADMIN') OR
                        (m.role = 'MEMBER' AND a.owner_id = :actor)), FALSE), NULL, NULL
                FROM governance_asset a
                JOIN namespace n ON n.id = a.namespace_id
                JOIN namespace_member m ON m.namespace_id = n.id AND m.user_id = :actor
                LEFT JOIN user_account o ON o.id = a.owner_id AND o.status = 'ACTIVE'
                LEFT JOIN governance_asset_version approved
                    ON (approved.registry_id, approved.asset_type, approved.stable_id, approved.immutable_version_id)
                        = (a.registry_id, a.asset_type, a.stable_id, a.approved_version_id)
                LEFT JOIN LATERAL (
                    SELECT v.governance_state FROM governance_asset_version v
                    WHERE (v.registry_id, v.asset_type, v.stable_id) = (a.registry_id, a.asset_type, a.stable_id)
                    ORDER BY (v.governance_state = 'pending') DESC, v.created_at DESC, v.immutable_version_id
                    LIMIT 1
                ) recent ON TRUE
                WHERE a.registry_id = :registry AND (
                    m.role IN ('OWNER','ADMIN') OR
                    (m.role = 'MEMBER' AND (a.owner_id = :actor OR a.visibility = 'NAMESPACE_ONLY')))
            )
            """.formatted(SUITE_REVIEW_JOIN, SUITE_VERSION_ACL);

    private static final String FILTERS = """
            WHERE (:q = '' OR strpos(lower(name), :q) > 0 OR strpos(lower(stable_id), :q) > 0)
              AND (:type = '' OR asset_type = :type)
              AND (:namespace = '' OR namespace = :namespace)
              AND (:owner = '' OR owner_id = :owner)
              AND (:category = '' OR business_category = :category)
              AND (:state = '' OR state = :state)
              AND (:source = '' OR source_mode = :source)
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public CatalogQueryRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    Page<Asset> list(String registry, String actor, Filters filters, int page, int size) {
        var params = filters(registry, actor, filters)
                .addValue("limit", size).addValue("offset", (long) page * size);
        List<Asset> assets = jdbc.query(ASSETS + "SELECT * FROM visible_asset " + FILTERS + """
                ORDER BY lower(name), asset_type, stable_id
                LIMIT :limit OFFSET :offset
                """, params, (rs, index) -> asset(registry, rs));
        long total = jdbc.queryForObject(ASSETS + "SELECT count(*) FROM visible_asset " + FILTERS, params, Long.class);
        return new Page<>(assets, total, page, size);
    }

    Summary summary(String registry, String actor, Filters filters) {
        var counts = jdbc.query(ASSETS + """
                SELECT asset_type, state, owner_id, GROUPING(asset_type, state, owner_id), count(*)
                FROM visible_asset
                """ + FILTERS + """
                GROUP BY GROUPING SETS ((asset_type), (state), (owner_id), ())
                """, filters(registry, actor, filters), (rs, index) -> new Count(
                rs.getString(1), rs.getString(2), rs.getString(3), rs.getInt(4), rs.getLong(5)));
        Map<String, Long> types = new LinkedHashMap<>();
        Map<String, Long> states = new LinkedHashMap<>();
        Map<String, Long> owners = new LinkedHashMap<>();
        long total = 0;
        long unassigned = 0;
        for (Count count : counts) {
            switch (count.group()) {
                case 3 -> types.put(count.type(), count.total());
                case 5 -> states.put(count.state(), count.total());
                case 6 -> {
                    if (count.owner() == null) {
                        unassigned = count.total();
                    } else {
                        owners.put(count.owner(), count.total());
                    }
                }
                case 7 -> total = count.total();
                default -> throw new IllegalStateException("Unexpected catalog grouping");
            }
        }
        return new Summary(total, types, states, owners, unassigned, null);
    }

    Optional<Asset> asset(AssetRef ref, String actor) {
        return jdbc.query(ASSETS + """
                SELECT * FROM visible_asset WHERE asset_type = :type AND stable_id = :stableId
                """, params(ref, actor), (rs, index) -> asset(ref.registryId(), rs)).stream().findFirst();
    }

    Page<Draft> versions(Asset asset, String actor, int page, int size) {
        var params = params(asset.assetRef(), actor)
                .addValue("limit", size).addValue("offset", (long) page * size);
        String selection = versionSelection(asset);
        var versions = jdbc.query(selection + """
                SELECT * FROM visible_version ORDER BY created_at DESC, immutable_version_id
                LIMIT :limit OFFSET :offset
                """, params, (row, index) -> version(asset.assetRef(), row));
        long total = jdbc.queryForObject(selection + "SELECT count(*) FROM visible_version", params, Long.class);
        return new Page<>(versions, total, page, size);
    }

    Optional<Draft> version(Asset asset, String actor, String id) {
        return jdbc.query(versionSelection(asset) + """
                SELECT * FROM visible_version WHERE immutable_version_id = :versionId
                """, params(asset.assetRef(), actor).addValue("versionId", id),
                (row, index) -> version(asset.assetRef(), row)).stream().findFirst();
    }

    Optional<Long> lockDraftNamespace(String actor, String slug, boolean newAsset) {
        String role = newAsset ? "m.role IN ('OWNER','ADMIN')" : "m.role IN ('OWNER','ADMIN','MEMBER')";
        return jdbc.query("""
                SELECT n.id FROM namespace n
                JOIN namespace_member m ON m.namespace_id = n.id AND m.user_id = :actor
                WHERE n.slug = :slug AND n.status = 'ACTIVE' AND %s
                FOR SHARE OF n, m
                """.formatted(role), new MapSqlParameterSource("actor", actor).addValue("slug", slug),
                (rs, index) -> rs.getLong(1)).stream().findFirst();
    }

    List<String> draftNamespaces(String actor) {
        return jdbc.queryForList("""
                SELECT n.slug FROM namespace n
                JOIN namespace_member m ON m.namespace_id = n.id AND m.user_id = :actor
                WHERE n.status = 'ACTIVE' AND m.role IN ('OWNER','ADMIN')
                ORDER BY n.slug
                """, new MapSqlParameterSource("actor", actor), String.class);
    }

    private String versionSelection(Asset asset) {
        if (asset.sourceMode() != SourceMode.native_registry) {
            return """
                    WITH visible_version AS (
                        SELECT immutable_version_id, resolved_version, governance_state, created_at,
                            CAST(NULL AS varchar) AS native_state, revision, external_revision, descriptor_description
                        FROM governance_asset_version
                        WHERE registry_id = :registry AND asset_type = :type AND stable_id = :stableId
                    )
                    """;
        }
        if (asset.assetRef().assetType() == Type.skill) {
            return SKILL_RIGHTS + """
                    , visible_version AS (
                        SELECT CAST(v.id AS varchar) AS immutable_version_id, v.version AS resolved_version,
                            'ungoverned' AS governance_state, v.status AS native_state, v.created_at,
                            CAST(NULL AS bigint) AS revision, CAST(NULL AS varchar) AS external_revision,
                            CAST(NULL AS varchar) AS descriptor_description
                        FROM visible_skill s JOIN skill_version v ON v.skill_id = s.id
                        WHERE s.id = CAST(:stableId AS bigint) AND (v.status = 'PUBLISHED' OR s.manages)
                    )
                    """;
        }
        return """
                WITH visible_version AS (
                    SELECT CAST(v.id AS varchar) AS immutable_version_id, v.version AS resolved_version,
                        'ungoverned' AS governance_state, v.status AS native_state, v.created_at,
                        CAST(NULL AS bigint) AS revision, CAST(NULL AS varchar) AS external_revision,
                        CAST(NULL AS varchar) AS descriptor_description
                    FROM skill_suite s JOIN skill_suite_version v ON v.suite_id = s.id
                    JOIN namespace n ON n.id = s.namespace_id
                    LEFT JOIN namespace_member m ON m.namespace_id = n.id AND m.user_id = :actor
                    %s
                    WHERE s.id = CAST(:stableId AS bigint)
                      AND (n.status IN ('ACTIVE','FROZEN') OR (n.status = 'ARCHIVED' AND m.role IN ('OWNER','ADMIN','MEMBER')))
                      AND (%s)
                )
                """.formatted(SUITE_REVIEW_JOIN, SUITE_VERSION_ACL);
    }

    private Asset asset(String registry, ResultSet row) throws SQLException {
        var ref = new AssetRef(registry, Type.valueOf(row.getString("asset_type")), row.getString("stable_id"));
        String approved = row.getString("approved_version_id");
        String owner = row.getString("owner_id");
        String risk = row.getString("risk");
        String slug = row.getString("native_slug");
        var sourceMode = SourceMode.valueOf(row.getString("source_mode"));
        return new Asset(ref, row.getString("namespace"), row.getString("name"), row.getString("business_category"),
                row.getString("creator_id"), owner == null ? List.of() : List.of(owner), owner,
                risk == null ? null : Risk.valueOf(risk), row.getString("visibility"), sourceMode,
                row.getString("authority_id"), approved == null ? null : new VersionRef(ref, approved),
                SourceHealth.unverified(), State.valueOf(row.getString("state")), row.getBoolean("can_draft"),
                slug == null ? null : new NativeLocation(slug, row.getString("native_version")),
                row.getString("external_asset_id"));
    }

    private Draft version(AssetRef asset, ResultSet row) throws SQLException {
        String description = row.getString("descriptor_description");
        Instant createdAt = row.getObject("created_at", OffsetDateTime.class).toInstant();
        return new Draft(new VersionRef(asset, row.getString("immutable_version_id")), row.getString("resolved_version"),
                State.valueOf(row.getString("governance_state")), row.getString("native_state"),
                new SourceSnapshot(row.getString("external_revision"), null, null), List.of(),
                description == null ? null : new Descriptor(description), row.getObject("revision", Long.class), createdAt);
    }

    private MapSqlParameterSource params(AssetRef ref, String actor) {
        return new MapSqlParameterSource("registry", ref.registryId())
                .addValue("actor", actor)
                .addValue("type", ref.assetType().name())
                .addValue("stableId", ref.stableId());
    }

    private MapSqlParameterSource filters(String registry, String actor, Filters filters) {
        return new MapSqlParameterSource("registry", registry).addValue("actor", actor)
                .addValue("q", blank(filters.q()).toLowerCase(Locale.ROOT))
                .addValue("type", blank(filters.assetType()))
                .addValue("namespace", blank(filters.namespace()))
                .addValue("owner", blank(filters.ownerId()))
                .addValue("category", blank(filters.businessCategory()))
                .addValue("state", blank(filters.state()))
                .addValue("source", blank(filters.sourceMode()));
    }

    private String blank(Object value) {
        return value == null ? "" : value.toString();
    }

    private record Count(String type, String state, String owner, int group, long total) {}
}
