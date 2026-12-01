package com.iflytek.skillhub.governance.catalog;

import static com.iflytek.skillhub.domain.governance.CatalogAsset.*;
import static com.iflytek.skillhub.governance.catalog.CatalogDtos.*;
import static com.iflytek.skillhub.domain.governance.CatalogVersionRelations.*;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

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
    static final String DELETED = "DELETED";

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

    private static final String DELETED_SKILL_RIGHTS = """
            , visible_deleted_skill AS (
                SELECT h.*, n.slug AS namespace
                FROM governance_deleted_skill_version h
                JOIN namespace n ON n.id = h.namespace_id
                LEFT JOIN skill live ON live.id = h.skill_id
                LEFT JOIN visible_skill managed ON managed.id = live.id AND managed.manages
                LEFT JOIN namespace_member m ON m.namespace_id = n.id AND m.user_id = :actor
                WHERE (managed.id IS NOT NULL AND managed.namespace_id = h.namespace_id)
                    OR (live.id IS NULL AND m.role IN ('OWNER', 'ADMIN'))
            )
            """;

    private static final String DELETED_SKILL_FIELDS = """
            CAST(h.version_id AS varchar) AS immutable_version_id, h.resolved_version,
            'ungoverned' AS governance_state, '%s' AS native_state, h.created_at,
            CAST(NULL AS bigint) AS revision, CAST(NULL AS varchar) AS external_revision,
            CAST(NULL AS varchar) AS descriptor_description, CAST(NULL AS jsonb) AS descriptor_definition
            """.formatted(DELETED);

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
    private final ObjectMapper mapper;

    public CatalogQueryRepository(NamedParameterJdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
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

    Optional<DeletedSkillVersion> deletedSkillVersion(VersionRef ref, String actor) {
        if (ref.assetRef().assetType() != Type.skill) {
            return Optional.empty();
        }
        return jdbc.query(SKILL_RIGHTS + DELETED_SKILL_RIGHTS + "SELECT h.namespace, " + DELETED_SKILL_FIELDS + """
                FROM visible_deleted_skill h WHERE h.skill_id = :nativeStableId AND h.version_id = :nativeVersionId
                """, edgeParams(ref, actor), (row, index) ->
                new DeletedSkillVersion(version(ref.assetRef(), row), row.getString("namespace"))).stream().findFirst();
    }

    boolean lockNativeSkillVersion(VersionRef ref) {
        // Native deletion must wait for an accepted event and its projection to commit.
        return !jdbc.queryForList("""
                SELECT id FROM skill_version
                WHERE skill_id = :nativeStableId AND id = :nativeVersionId
                FOR SHARE
                """, edgeParams(ref, ""), Long.class).isEmpty();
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
                            CAST(NULL AS varchar) AS native_state, revision, external_revision, descriptor_description, descriptor_definition
                        FROM governance_asset_version
                        WHERE registry_id = :registry AND asset_type = :type AND stable_id = :stableId
                    )
                    """;
        }
        if (asset.assetRef().assetType() == Type.skill) {
            return SKILL_RIGHTS + DELETED_SKILL_RIGHTS + """
                    , visible_version AS (
                        SELECT CAST(v.id AS varchar) AS immutable_version_id, v.version AS resolved_version,
                            'ungoverned' AS governance_state, v.status AS native_state, v.created_at,
                            CAST(NULL AS bigint) AS revision, CAST(NULL AS varchar) AS external_revision,
                            CAST(NULL AS varchar) AS descriptor_description, CAST(NULL AS jsonb) AS descriptor_definition
                        FROM visible_skill s JOIN skill_version v ON v.skill_id = s.id
                        WHERE s.id = CAST(:stableId AS bigint) AND (v.status = 'PUBLISHED' OR s.manages)
                        UNION ALL
                        SELECT %s FROM visible_deleted_skill h WHERE h.skill_id = CAST(:stableId AS bigint)
                    )
                    """.formatted(DELETED_SKILL_FIELDS);
        }
        return """
                WITH visible_version AS (
                    SELECT CAST(v.id AS varchar) AS immutable_version_id, v.version AS resolved_version,
                        'ungoverned' AS governance_state, v.status AS native_state, v.created_at,
                        CAST(NULL AS bigint) AS revision, CAST(NULL AS varchar) AS external_revision,
                        CAST(NULL AS varchar) AS descriptor_description, CAST(NULL AS jsonb) AS descriptor_definition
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
                SourceHealth.unverified(), State.valueOf(row.getString("state")), row.getBoolean("can_draft"), false,
                slug == null ? null : new NativeLocation(slug, row.getString("native_version")),
                row.getString("external_asset_id"));
    }

    private Draft version(AssetRef asset, ResultSet row) throws SQLException {
        String description = row.getString("descriptor_description");
        Instant createdAt = row.getObject("created_at", OffsetDateTime.class).toInstant();
        return new Draft(new VersionRef(asset, row.getString("immutable_version_id")), row.getString("resolved_version"),
                State.valueOf(row.getString("governance_state")), row.getString("native_state"),
                new SourceSnapshot(row.getString("external_revision"), null, null), List.of(),
                descriptor(description, row.getString("descriptor_definition")), row.getObject("revision", Long.class),
                createdAt, List.of());
    }

    private Descriptor descriptor(String description, String definition) {
        if (definition == null) {
            return description == null ? null : new Descriptor(description);
        }
        try {
            var structured = mapper.readValue(definition, Descriptor.class);
            return new Descriptor(description, structured.workflow(), structured.contract());
        } catch (JsonProcessingException invalid) {
            throw new IllegalStateException("Cannot read catalog descriptor", invalid);
        }
    }

    boolean activeMember(String namespace, String actor) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM namespace n
                    JOIN namespace_member m ON m.namespace_id = n.id
                    WHERE n.slug = :namespace AND n.status = 'ACTIVE' AND m.user_id = :actor
                      AND m.role IN ('OWNER','ADMIN','MEMBER'))
                """, new MapSqlParameterSource("namespace", namespace).addValue("actor", actor), Boolean.class));
    }

    boolean lockActiveActor(String actor) {
        return !jdbc.queryForList("""
                SELECT id FROM user_account WHERE id = :actor AND status = 'ACTIVE' FOR SHARE
                """, new MapSqlParameterSource("actor", actor), String.class).isEmpty();
    }

    /**
     * Lock the current authority rows and any existing membership before re-reading approval prerequisites.
     * Missing projections fail closed and native writers keep their existing lock/transaction boundaries.
     */
    boolean lockApprovalTarget(Asset asset, VersionRef ref, String actor) {
        var parameters = params(ref.assetRef(), actor).addValue("versionId", ref.immutableVersionId())
                .addValue("namespace", asset.namespace());
        if (!jdbc.query("""
                SELECT n.id FROM namespace n WHERE n.slug = :namespace AND n.status = 'ACTIVE' FOR SHARE
                """, parameters, (row, index) -> row.getLong(1)).isEmpty()) {
            jdbc.query("""
                    SELECT m.namespace_id FROM namespace_member m JOIN namespace n ON n.id = m.namespace_id
                    WHERE n.slug = :namespace AND m.user_id = :actor FOR SHARE OF m
                    """, parameters, (row, index) -> row.getLong(1));
        } else {
            return false;
        }

        String rows = switch (asset.sourceMode()) {
            case descriptor, external -> """
                    SELECT a.stable_id FROM governance_asset a
                    JOIN namespace n ON n.id = a.namespace_id
                    WHERE (a.registry_id, a.asset_type, a.stable_id) = (:registry, :type, :stableId)
                      AND n.slug = :namespace
                    FOR SHARE OF a
                    """;
            case native_registry -> ref.assetRef().assetType() == Type.skill ? """
                    SELECT v.id FROM skill_version v JOIN skill s ON s.id = v.skill_id
                    JOIN namespace n ON n.id = s.namespace_id
                    WHERE v.id = CAST(:versionId AS bigint) AND s.id = CAST(:stableId AS bigint)
                      AND n.slug = :namespace
                    FOR SHARE OF v, s
                    """ : """
                    SELECT v.id FROM skill_suite_version v JOIN skill_suite s ON s.id = v.suite_id
                    JOIN namespace n ON n.id = s.namespace_id
                    WHERE v.id = CAST(:versionId AS bigint) AND s.id = CAST(:stableId AS bigint)
                      AND n.slug = :namespace
                    FOR SHARE OF v, s
                    """;
        };
        return !jdbc.query(rows, parameters, (row, index) -> row.getString(1)).isEmpty();
    }

    boolean installableSkill(VersionRef ref) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM skill_version v JOIN skill s ON s.id = v.skill_id
                    WHERE v.id = CAST(:versionId AS bigint) AND s.id = CAST(:stableId AS bigint)
                      AND v.status = 'PUBLISHED' AND v.download_ready AND v.yanked_at IS NULL
                      AND s.status = 'ACTIVE' AND NOT s.hidden)
                """, params(ref.assetRef(), "").addValue("versionId", ref.immutableVersionId()), Boolean.class));
    }

    List<Edge> nativeSuiteEdges(VersionRef ref) {
        return jdbc.query(nativeEdgesSql(false, false), edgeParams(ref, ""), (row, index) -> edge(ref.assetRef().registryId(), row));
    }

    /**
     * Limit only after both version endpoints are authorized. The origin is either a requested,
     * authorized version or a neighbor authorized by this same projection on the previous hop.
     */
    List<RelatedVersion> neighbors(VersionRef origin, String actor, boolean reverse, int depth, int limit) {
        String originKey = reverse ? "to" : "from";
        String neighborKey = reverse ? "from" : "to";
        String sql = ASSETS + DELETED_SKILL_RIGHTS + """
                , edges AS (
                    SELECT from_type, from_id, from_version_id, to_type, to_id, to_version_id,
                           kind, required, role, step_id, display_snapshot, position
                    FROM governance_asset_version_edge
                    WHERE registry_id = :registry AND (%1$s_type, %1$s_id, %1$s_version_id) =
                          (:type, :stableId, :versionId)
                    UNION ALL
                    %3$s
                )
                SELECT e.*, COALESCE(a.namespace, h.namespace) AS namespace,
                    COALESCE(a.name, e.%2$s_id) AS name, a.owner_id,
                    COALESCE(g.resolved_version, sk.version, su.version, h.resolved_version) AS resolved_version
                FROM edges e
                LEFT JOIN visible_asset a ON (a.asset_type, a.stable_id) = (e.%2$s_type, e.%2$s_id)
                LEFT JOIN visible_deleted_skill h ON e.%2$s_type = 'skill'
                    AND h.version_id = %4$s AND h.skill_id = %7$s
                LEFT JOIN governance_asset_version g ON a.source_mode <> 'native_registry'
                    AND (g.registry_id, g.asset_type, g.stable_id, g.immutable_version_id) =
                        (:registry, e.%2$s_type, e.%2$s_id, e.%2$s_version_id)
                LEFT JOIN LATERAL (
                    SELECT v.version FROM skill_version v JOIN visible_skill s ON s.id = v.skill_id
                    WHERE a.source_mode = 'native_registry' AND a.asset_type = 'skill'
                      AND v.id = %4$s AND CAST(s.id AS varchar) = a.stable_id
                      AND (v.status = 'PUBLISHED' OR s.manages)
                ) sk ON TRUE
                LEFT JOIN LATERAL (
                    SELECT v.version FROM skill_suite_version v JOIN skill_suite s ON s.id = v.suite_id
                    JOIN namespace n ON n.id = s.namespace_id
                    LEFT JOIN namespace_member m ON m.namespace_id = n.id AND m.user_id = :actor
                    %5$s
                    WHERE a.source_mode = 'native_registry' AND a.asset_type = 'suite'
                      AND v.id = %4$s AND CAST(s.id AS varchar) = a.stable_id AND (%6$s)
                ) su ON TRUE
                WHERE COALESCE(g.resolved_version, sk.version, su.version, h.resolved_version) IS NOT NULL
                ORDER BY e.%2$s_type, e.%2$s_id, e.%2$s_version_id, e.position, e.kind
                LIMIT :limit
                """.formatted(originKey, neighborKey, nativeEdgesSql(reverse, true),
                safeNativeId("e." + neighborKey + "_version_id"), SUITE_REVIEW_JOIN, SUITE_VERSION_ACL,
                safeNativeId("e." + neighborKey + "_id"));

        return jdbc.query(sql, edgeParams(origin, actor).addValue("limit", limit), (row, index) -> {
            Edge edge = edge(origin.assetRef().registryId(), row);
            return new RelatedVersion(reverse ? edge.from() : edge.to(), row.getString("resolved_version"),
                    row.getString("namespace"), row.getString("name"), row.getString("owner_id"), depth, List.of(edge));
        });
    }

    private static String nativeEdgesSql(boolean reverse, boolean includeDeleted) {
        String origin = reverse
                ? ":type = 'skill' AND m.skill_id = :nativeStableId AND m.skill_version_id = :nativeVersionId"
                : ":type = 'suite' AND v.suite_id = :nativeStableId AND v.id = :nativeVersionId";
        String members = """
                SELECT v.suite_id, v.id AS suite_version_id, m.skill_id, m.skill_version_id, m.position, m.entry
                FROM skill_suite_version_member m JOIN skill_suite_version v ON v.id = m.suite_version_id
                WHERE m.skill_id IS NOT NULL AND m.skill_version_id IS NOT NULL AND %s
                """.formatted(origin);
        if (includeDeleted) {
            String deletedOrigin = reverse
                    ? ":type = 'skill' AND h.skill_id = :nativeStableId AND h.version_id = :nativeVersionId"
                    : origin;
            members += """
                    UNION ALL
                    SELECT v.suite_id, v.id, h.skill_id, h.version_id, m.position, m.entry
                    FROM governance_deleted_suite_member d
                    JOIN governance_deleted_skill_version h ON h.version_id = d.version_id
                    JOIN skill_suite_version_member m ON m.id = d.member_id
                    JOIN skill_suite_version v ON v.id = m.suite_version_id
                    WHERE %s
                    """.formatted(deletedOrigin);
        }
        return """
                SELECT CAST('suite' AS varchar) AS from_type, CAST(m.suite_id AS varchar) AS from_id,
                       CAST(m.suite_version_id AS varchar) AS from_version_id, CAST('skill' AS varchar) AS to_type,
                       CAST(m.skill_id AS varchar) AS to_id, CAST(m.skill_version_id AS varchar) AS to_version_id,
                       edge.kind, true AS required, edge.kind AS role, CAST(NULL AS varchar) AS step_id,
                       CAST(NULL AS varchar) AS display_snapshot, m.position
                FROM (%s) m
                CROSS JOIN LATERAL (
                    SELECT CAST('member' AS varchar) AS kind UNION ALL SELECT 'entry' WHERE m.entry
                ) edge
                """.formatted(members);
    }

    record DeletedSkillVersion(Draft version, String namespace) {}

    private MapSqlParameterSource edgeParams(VersionRef ref, String actor) {
        return params(ref.assetRef(), actor).addValue("versionId", ref.immutableVersionId())
                .addValue("nativeStableId", nativeId(ref.assetRef().stableId()), java.sql.Types.BIGINT)
                .addValue("nativeVersionId", nativeId(ref.immutableVersionId()), java.sql.Types.BIGINT);
    }

    private static Long nativeId(String value) {
        try {
            long id = Long.parseLong(value);
            return id > 0 && Long.toString(id).equals(value) ? id : null;
        } catch (NumberFormatException invalid) {
            return null;
        }
    }

    private static String safeNativeId(String column) {
        return """
                CASE WHEN %1$s ~ '^[1-9][0-9]{0,18}$' THEN
                    CASE WHEN CAST(%1$s AS numeric) <= 9223372036854775807 THEN CAST(%1$s AS bigint) END
                END
                """.formatted(column);
    }

    private Edge edge(String registry, ResultSet row) throws SQLException {
        return new Edge(edgeRef(registry, "from", row), edgeRef(registry, "to", row),
                Kind.fromWire(row.getString("kind")), row.getBoolean("required"), row.getString("role"),
                row.getString("step_id"), row.getString("display_snapshot"));
    }

    private VersionRef edgeRef(String registry, String prefix, ResultSet row) throws SQLException {
        return new VersionRef(new AssetRef(registry, Type.valueOf(row.getString(prefix + "_type")),
                row.getString(prefix + "_id")), row.getString(prefix + "_version_id"));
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
