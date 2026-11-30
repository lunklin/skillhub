package com.iflytek.skillhub.governance.catalog;

import static com.iflytek.skillhub.domain.governance.CatalogAsset.*;
import static com.iflytek.skillhub.governance.catalog.CatalogDtos.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.iflytek.skillhub.auth.rbac.PlatformPrincipal;
import com.iflytek.skillhub.domain.audit.AuditLogService;
import com.iflytek.skillhub.domain.skill.SkillFingerprint;
import com.iflytek.skillhub.domain.skill.service.SkillQueryService;
import com.iflytek.skillhub.domain.suite.SkillSuiteQueryService;
import com.iflytek.skillhub.dto.ComplianceSnapshotResponse;
import com.iflytek.skillhub.infra.governance.JdbcCatalogDraftRepository;
import com.iflytek.skillhub.observability.RequestIdAccessor;
import com.iflytek.skillhub.service.ComplianceSnapshotProjectionService;
import com.iflytek.skillhub.support.PostgresTestImage;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@DataJpaTest(properties = {
        "skillhub.governance.catalog.enabled=true",
        "skillhub.governance.registry-id=catalog-demo",
        "skillhub.governance.catalog.external-authorities=demo-source",
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("test")
@Testcontainers
@Import({CatalogService.class, CatalogQueryRepository.class, JdbcCatalogDraftRepository.class,
        AuditLogService.class, RequestIdAccessor.class, CatalogNativeSkillSnapshot.class, CatalogTrustedVersionReader.class,
        CatalogPostgresTest.Time.class, JdbcCatalogSourceObservationReader.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class CatalogPostgresTest {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(PostgresTestImage.name())
            .withNetwork(Network.newNetwork());

    @DynamicPropertySource
    static void dataSource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");

        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @TestConfiguration
    static class Time {
        @Bean Clock catalogClock() { return Clock.systemUTC(); }
    }

    @Autowired CatalogService catalog;
    @Autowired CatalogTrustedVersionReader trusted;
    @Autowired JdbcTemplate jdbc;
    @MockBean ComplianceSnapshotProjectionService compliance;
    @MockBean SkillQueryService skillQueries;
    @MockBean SkillSuiteQueryService suiteQueries;
    @SpyBean AuditLogService audit;

    private String owner;
    private String peer;
    private String outsider;
    private String namespace;
    private long namespaceId;

    @BeforeEach
    void createFixture() {
        String id = UUID.randomUUID().toString();
        owner = "owner-" + id;
        peer = "peer-" + id;
        outsider = "outsider-" + id;
        namespace = "catalog-" + id;
        for (String user : List.of(owner, peer, outsider)) {
            jdbc.update("INSERT INTO user_account (id, display_name) VALUES (?, ?)", user, user);
        }
        namespaceId = jdbc.queryForObject("""
                INSERT INTO namespace (slug, display_name, type, created_by)
                VALUES (?, ?, 'TEAM', ?) RETURNING id
                """, Long.class, namespace, "Synthetic space", owner);
        jdbc.update("""
                INSERT INTO namespace_member (namespace_id, user_id, role) VALUES (?, ?, 'OWNER'), (?, ?, 'MEMBER')
                """, namespaceId, owner, namespaceId, peer);
    }

    @Test
    void liveProjectionUsesTypedIdsAndAppliesAclBeforeFiltersCountsAndPaging() {
        long first = skill(owner, "PUBLIC");
        long second = skill(peer, "PRIVATE");
        long suite = jdbc.queryForObject("""
                INSERT INTO skill_suite (namespace_id, slug, display_name, created_by)
                VALUES (?, 'same-coordinate', 'Shared name', ?) RETURNING id
                """, Long.class, namespaceId, owner);
        long suiteVersion = jdbc.queryForObject("""
                INSERT INTO skill_suite_version (suite_id, version, display_name, visibility, status, created_by)
                VALUES (?, 'v1', 'Shared name', 'PUBLIC', 'PUBLISHED', ?) RETURNING id
                """, Long.class, suite, owner);
        jdbc.update("UPDATE skill_suite SET latest_version_id = ? WHERE id = ?", suiteVersion, suite);

        var ownerPage = catalog.list(principal(owner), filters(null, null), 0, 2);
        var nextPage = catalog.list(principal(owner), filters(null, null), 1, 2);
        var all = java.util.stream.Stream.concat(ownerPage.items().stream(), nextPage.items().stream())
                .map(Asset::assetRef).toList();
        assertThat(all).containsExactlyInAnyOrder(ref(Type.skill, first), ref(Type.skill, second), ref(Type.suite, suite));
        assertThat(ownerPage.total()).isEqualTo(3);
        assertThat(nextPage.total()).isEqualTo(3);
        assertThat(catalog.list(principal(owner), filters(null, null), 99, 2).total()).isEqualTo(3);
        assertThat(catalog.list(principal(owner), filters(null, null), 0, 2)).isEqualTo(ownerPage);

        var visible = catalog.summary(principal(outsider), filters(null, null));
        assertThat(visible.total()).isEqualTo(2);
        assertThat(visible.byType()).containsEntry("skill", 1L).containsEntry("suite", 1L);
        assertThat(visible.byOwner()).doesNotContainKey(peer);
        assertThat(catalog.summary(principal(outsider), filters(peer, null)).total()).isZero();
        assertThat(catalog.summary(principal(outsider), filters(null, State.approved)).total()).isZero();
        assertThatThrownBy(() -> catalog.asset(principal(outsider), Type.skill, Long.toString(second)))
                .isInstanceOf(CatalogException.class).hasMessage("error.catalog.unavailable");
        assertThat(catalog.version(principal(outsider), Type.suite, Long.toString(suite), Long.toString(suiteVersion))
                .nativeState()).isEqualTo("PUBLISHED");
        assertThat(catalog.asset(principal(owner), Type.skill, Long.toString(first)).approvedVersionRef()).isNull();
        assertThat(catalog.versions(principal(owner), Type.skill, Long.toString(first), 0, 20).items())
                .singleElement().satisfies(version -> {
                    assertThat(version.governanceState()).isEqualTo(State.ungoverned);
                    assertThat(version.nativeState()).isEqualTo("PUBLISHED");
                });
    }

    @Test
    void registersAllDescriptorTypesAndExternalDraftsWithSafeOwnershipAndRevisionChecks() {
        for (Type type : Set.of(Type.workflow, Type.agent, Type.tool, Type.contract, Type.prompt_rules)) {
            var stored = catalog.register(principal(owner), descriptor(type));
            assertThat(stored.asset().creatorId()).isEqualTo(owner);
            assertThat(stored.asset().ownerId()).isEqualTo(owner);
            assertThat(stored.version().descriptor().description()).isEqualTo("Synthetic description");
            assertThat(stored.version().revision()).isEqualTo(1);
        }
        var asset = catalog.register(principal(owner), external("revision-1"));
        String stableId = asset.asset().assetRef().stableId();
        String versionId = asset.version().versionRef().immutableVersionId();
        assertThat(asset.asset().sourceHealth()).isEqualTo(SourceHealth.unverified());
        assertThat(asset.version().nativeState()).isNull();
        assertThat(catalog.summary(principal(owner), filters(null, State.draft)).total()).isEqualTo(6);
        assertThat(catalog.summary(principal(peer), filters(null, null)).total()).isZero();
        assertThatThrownBy(() -> catalog.register(principal(owner), external("revision-2")))
                .isInstanceOf(CatalogException.class).hasMessage("error.request.conflict");
        assertThatThrownBy(() -> catalog.addVersion(principal(owner), Type.knowledge, stableId,
                new VersionRequest("v2", "latest", null))).isInstanceOf(CatalogException.class);
        assertThatThrownBy(() -> catalog.addVersion(principal(peer), Type.knowledge, stableId,
                new VersionRequest("v2", "revision-2", null))).hasMessage("error.catalog.unavailable");

        VersionRequest revised = new VersionRequest("v1", "revision-fixed", null);
        var updated = catalog.editVersion(principal(owner), Type.knowledge, stableId, versionId, new EditRequest(1L, revised));
        assertThat(updated.revision()).isEqualTo(2);
        assertThatThrownBy(() -> catalog.editVersion(principal(owner), Type.knowledge, stableId, versionId,
                new EditRequest(1L, new VersionRequest("v1", "revision-stale", null))))
                .hasMessage("error.request.conflict");
        assertThat(catalog.version(principal(owner), Type.knowledge, stableId, versionId)).isEqualTo(updated);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM audit_log WHERE actor_user_id = ? AND action LIKE 'GOVERNANCE_DRAFT_%'
                """, Long.class, owner)).isEqualTo(7);
    }

    @Test
    void sourceHealthComparesTrustedEvidenceWithPinnedApprovalAndDoesNotMoveIt() {
        var registered = catalog.register(principal(owner), external("revision-1"));
        var ref = registered.asset().assetRef();
        String id = ref.stableId();
        var pinned = registered.version().versionRef();
        // Synthetic approval seeded directly. T02 has no approval command.
        jdbc.update("UPDATE governance_asset_version SET governance_state = 'approved' WHERE stable_id = ?", id);
        jdbc.update("UPDATE governance_asset SET approved_version_id = ? WHERE stable_id = ?", pinned.immutableVersionId(), id);

        catalog.addVersion(principal(owner), Type.knowledge, id, new VersionRequest("v2", "revision-2", null));
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        assertThat(catalog.asset(principal(owner), Type.knowledge, id).sourceHealth()).isEqualTo(SourceHealth.unverified());
        jdbc.update("""
                INSERT INTO governance_catalog_observation
                    (registry_id, asset_type, stable_id, authority_id, external_asset_id, outcome, observed_revision, checked_at)
                VALUES (?, 'knowledge', ?, 'untrusted-source', ?, 'OBSERVED', 'revision-1', ?)
                """, ref.registryId(), id, registered.asset().externalAssetId(), java.sql.Timestamp.from(now));
        assertThat(catalog.asset(principal(owner), Type.knowledge, id).sourceHealth()).isEqualTo(SourceHealth.unverified());
        jdbc.update("UPDATE governance_catalog_observation SET authority_id = 'demo-source' WHERE stable_id = ?", id);
        assertThat(catalog.asset(principal(owner), Type.knowledge, id).sourceHealth().state()).isEqualTo(HealthState.healthy);
        jdbc.update("UPDATE governance_catalog_observation SET observed_revision = 'revision-2' WHERE stable_id = ?", id);
        var drift = catalog.asset(principal(owner), Type.knowledge, id);
        assertThat(drift.sourceHealth()).isEqualTo(new SourceHealth(HealthState.drifted, "revision-2", now));
        assertThat(drift.approvedVersionRef()).isEqualTo(pinned);
        jdbc.update("""
                UPDATE governance_catalog_observation SET outcome = 'UNAVAILABLE', observed_revision = NULL WHERE stable_id = ?
                """, id);
        assertThat(catalog.asset(principal(owner), Type.knowledge, id).sourceHealth().state()).isEqualTo(HealthState.unavailable);
        assertThat(catalog.asset(principal(owner), Type.knowledge, id).approvedVersionRef()).isEqualTo(pinned);
    }

    @Test
    void nativeLinkRequiresAnUnambiguousResolutionForTheCaller() {
        long first = skill(owner, "PUBLIC");
        assertThat(catalog.asset(principal(outsider), Type.skill, Long.toString(first)).nativeLocation().slug())
                .isEqualTo("same-coordinate");

        long peerSkill = skill(peer, "PUBLIC");
        assertThat(catalog.asset(principal(outsider), Type.skill, Long.toString(first)).nativeLocation()).isNull();
        assertThat(catalog.asset(principal(outsider), Type.skill, Long.toString(peerSkill)).nativeLocation()).isNull();
        assertThat(catalog.asset(principal(owner), Type.skill, Long.toString(first)).nativeLocation().slug())
                .isEqualTo("same-coordinate");
        assertThat(catalog.asset(principal(owner), Type.skill, Long.toString(peerSkill)).nativeLocation()).isNull();
    }

    @Test
    void trustedReaderChecksFixedIdentityNamespaceAvailabilityAndSeparateDigests() {
        long skillId = skill(owner, "PRIVATE");
        long versionId = jdbc.queryForObject("SELECT latest_version_id FROM skill WHERE id = ?", Long.class, skillId);
        var ref = new VersionRef(ref(Type.skill, skillId), Long.toString(versionId));
        String sha = "ab".repeat(32);
        String fingerprint = SkillFingerprint.compute(List.of(new SkillFingerprint.FileHash("SKILL.md", sha)));
        jdbc.update("""
                INSERT INTO skill_file (version_id, file_path, file_size, sha256, storage_key)
                VALUES (?, 'SKILL.md', 20, ?, 'fixture-key')
                """, versionId, sha);
        when(compliance.fromParsedMetadataJson(isNull()))
                .thenReturn(new ComplianceSnapshotResponse("v1", List.of(), "fixture-compliance-digest"));
        when(skillQueries.resolveVersionById(eq(versionId), eq(owner), anyMap(), eq(Set.of())))
                .thenReturn(new SkillQueryService.ResolvedVersionDTO(
                        skillId, namespace, "same-coordinate", "v1", versionId, fingerprint, null, null));

        var snapshot = new SourceSnapshot(null, fingerprint, "fixture-compliance-digest");
        assertThat(trusted.verify(ref, namespace, "v1", owner, snapshot)).hasValueSatisfying(
                version -> assertThat(version.snapshot()).isEqualTo(snapshot));
        assertThat(catalog.version(principal(owner), Type.skill, Long.toString(skillId), Long.toString(versionId))
                .sourceSnapshot()).isEqualTo(snapshot);
        assertThat(trusted.verify(ref, namespace, "v1", peer, snapshot)).isEmpty();
        assertThat(trusted.verify(ref, namespace, "newer", owner, snapshot)).isEmpty();
        assertThat(trusted.verify(ref, "wrong-space", "v1", owner, snapshot)).isEmpty();
        assertThat(trusted.verify(ref, namespace, "v1", owner,
                new SourceSnapshot(null, "fixture-compliance-digest", fingerprint))).isEmpty();

        jdbc.update("UPDATE skill SET hidden = TRUE WHERE id = ?", skillId);
        assertThat(trusted.verify(ref, namespace, "v1", owner, snapshot)).isEmpty();
    }

    @Test
    void competingEditsOfTheSameRevisionHaveOneWinner() throws Exception {
        var initial = catalog.register(principal(owner), descriptor(Type.agent)).version();
        var ref = initial.versionRef();
        var start = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var one = workers.submit(() -> editAfter(start, ref, "First editor"));
            var two = workers.submit(() -> editAfter(start, ref, "Second editor"));
            start.countDown();
            assertThat(one.get(10, TimeUnit.SECONDS)
                    + two.get(10, TimeUnit.SECONDS)).isEqualTo(1);
        }
        assertThat(catalog.version(principal(owner), Type.agent, ref.assetRef().stableId(), ref.immutableVersionId())
                .revision()).isEqualTo(2);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM audit_log WHERE actor_user_id = ? AND action = 'GOVERNANCE_DRAFT_UPDATED'
                """, Long.class, owner)).isEqualTo(1);
    }

    private int editAfter(CountDownLatch start, VersionRef ref, String description) throws InterruptedException {
        if (!start.await(10, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Concurrent edit did not start");
        }
        try {
            catalog.editVersion(principal(owner), ref.assetRef().assetType(), ref.assetRef().stableId(),
                    ref.immutableVersionId(), new EditRequest(1L, new VersionRequest(
                            "v1", null, new DescriptorRequest(description))));
            return 1;
        } catch (CatalogException exception) {
            assertThat(exception.code()).isEqualTo("CONFLICT");
            return 0;
        }
    }

    @Test
    void auditFailureRollsBackBothAssetAndVersion() {
        doThrow(new IllegalStateException("synthetic audit failure")).when(audit).record(
                eq(owner), eq("GOVERNANCE_DRAFT_CREATED"), anyString(), isNull(), isNull(), isNull(), isNull(), anyString());
        assertThatThrownBy(() -> catalog.register(principal(owner), descriptor(Type.agent)))
                .hasMessage("synthetic audit failure");
        assertThat(catalog.list(principal(owner), filters(null, null), 0, 20).total()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM governance_asset_version WHERE creator_id = ?", Long.class, owner))
                .isZero();
    }

    @Test
    void rejectsLegacyScopeAndNonDelegatedPlatformRole() {
        var legacy = new PlatformPrincipal(owner, "Demo", null, null, "api_token", Set.of("SUPER_ADMIN"), Set.of("read"));
        assertThatThrownBy(() -> catalog.list(legacy, filters(null, null), 0, 20)).hasMessage("error.catalog.forbidden");
        var admin = new PlatformPrincipal(outsider, "Demo", null, null, "local", Set.of("SUPER_ADMIN"));
        assertThat(catalog.capabilities(admin).draftNamespaces()).isEmpty();
        assertThatThrownBy(() -> catalog.register(admin, descriptor(Type.agent))).hasMessage("error.catalog.unavailable");
    }

    private Filters filters(String ownerId, State state) {
        return new Filters(null, null, namespace, ownerId, null, state, null);
    }

    private long skill(String publisher, String visibility) {
        long id = jdbc.queryForObject("""
                INSERT INTO skill (namespace_id, slug, display_name, owner_id, created_by, visibility)
                VALUES (?, 'same-coordinate', 'Shared name', ?, ?, ?) RETURNING id
                """, Long.class, namespaceId, publisher, publisher, visibility);
        long version = jdbc.queryForObject("""
                INSERT INTO skill_version (skill_id, version, status, download_ready, created_by)
                VALUES (?, 'v1', 'PUBLISHED', TRUE, ?) RETURNING id
                """, Long.class, id, publisher);
        jdbc.update("UPDATE skill SET latest_version_id = ? WHERE id = ?", version, id);
        return id;
    }

    private PlatformPrincipal principal(String actor) {
        return new PlatformPrincipal(actor, "Demo user", null, null, "local", Set.of("USER"));
    }

    private AssetRef ref(Type type, long id) {
        return new AssetRef("catalog-demo", type, Long.toString(id));
    }

    private RegisterRequest descriptor(Type type) {
        return new RegisterRequest(type, namespace, "Synthetic asset", "demo", Risk.low, Visibility.PRIVATE,
                SourceMode.descriptor, null, null, new VersionRequest("v1", null, new DescriptorRequest("Synthetic description")));
    }

    private RegisterRequest external(String revision) {
        return new RegisterRequest(Type.knowledge, namespace, "External reference", "demo", Risk.low, Visibility.PRIVATE,
                SourceMode.external, "demo-source", "external-doc-" + namespace, new VersionRequest("v1", revision, null));
    }
}
