package com.iflytek.skillhub.governance.catalog;

import static com.iflytek.skillhub.domain.governance.CatalogAsset.*;
import static com.iflytek.skillhub.governance.catalog.CatalogDtos.*;
import static com.iflytek.skillhub.domain.governance.CatalogVersionRelations.*;
import static org.awaitility.Awaitility.await;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.iflytek.skillhub.auth.rbac.PlatformPrincipal;
import com.iflytek.skillhub.domain.audit.AuditLogService;
import com.iflytek.skillhub.domain.governance.ingest.GovernanceFailure;
import com.iflytek.skillhub.domain.governance.ingest.GovernanceIngestRepository;
import com.iflytek.skillhub.domain.governance.ingest.GovernanceSource.Credential;
import com.iflytek.skillhub.domain.governance.ingest.RunEvent;
import com.iflytek.skillhub.domain.skill.SkillFingerprint;
import com.iflytek.skillhub.domain.skill.VisibilityChecker;
import com.iflytek.skillhub.domain.review.ReviewPermissionChecker;
import com.iflytek.skillhub.domain.skill.service.SkillQueryService;
import com.iflytek.skillhub.domain.suite.SkillSuiteQueryService;
import com.iflytek.skillhub.domain.suite.SkillSuiteMemberStateResolver;
import com.iflytek.skillhub.dto.ComplianceSnapshotResponse;
import com.iflytek.skillhub.infra.governance.JdbcCatalogDraftRepository;
import com.iflytek.skillhub.infra.governance.JdbcCatalogVersionRelationRepository;
import com.iflytek.skillhub.infra.jpa.JdbcGovernanceIngestRepository;
import com.iflytek.skillhub.observability.RequestIdAccessor;
import com.iflytek.skillhub.service.ComplianceSnapshotProjectionService;
import com.iflytek.skillhub.service.governance.CatalogIngestVersionAuthority;
import com.iflytek.skillhub.service.governance.ingest.GovernanceIngestConfig;
import com.iflytek.skillhub.service.governance.ingest.GovernanceReceiver;
import com.iflytek.skillhub.support.PostgresTestImage;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@DataJpaTest(properties = {
        "skillhub.governance.catalog.enabled=true",
        "skillhub.governance.registry-id=catalog-demo",
        "skillhub.governance.ingest.enabled=true",
        "skillhub.governance.catalog.external-authorities=demo-source",
        "skillhub.governance.catalog.review-delegations=shared-workflows=reviewer,cycle-a=reviewer,cycle-b=reviewer,"
                + "lifecycle=reviewer,external-proof=reviewer,required-deps=reviewer,native-suite=reviewer,history=reviewer,"
                + "hidden-edit=reviewer,pinned-intake=reviewer",
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("test")
@Testcontainers
@Import({CatalogService.class, CatalogQueryRepository.class, JdbcCatalogDraftRepository.class,
        CatalogRelationGraph.class, JdbcCatalogVersionRelationRepository.class,
        SkillSuiteQueryService.class, SkillSuiteMemberStateResolver.class, ReviewPermissionChecker.class,
        AuditLogService.class, RequestIdAccessor.class, CatalogNativeSkillSnapshot.class, CatalogTrustedVersionReader.class,
        GovernanceIngestConfig.class, GovernanceReceiver.class, CatalogIngestVersionAuthority.class, JdbcGovernanceIngestRepository.class,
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
        @Bean VisibilityChecker visibilityChecker() { return new VisibilityChecker(skill -> true); }
        @Bean ObjectMapper catalogMapper() { return new ObjectMapper().findAndRegisterModules(); }
        @Bean Clock catalogClock() { return Clock.systemUTC(); }
    }

    @Autowired CatalogService catalog;
    @Autowired CatalogTrustedVersionReader trusted;
    @Autowired GovernanceReceiver receiver;
    @Autowired GovernanceIngestRepository intake;
    @Autowired ObjectMapper mapper;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;
    @MockitoBean ComplianceSnapshotProjectionService compliance;
    @MockitoBean SkillQueryService skillQueries;
    @MockitoSpyBean AuditLogService audit;

    private static final String REVIEWER = "reviewer";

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
    void nativeDeletionWaitsForFirstReceiptAndRetainsItsExactVersion() throws Exception {
        var fixture = intakeFixture();
        var verifying = new CountDownLatch(1);
        var commitIntake = new CountDownLatch(1);
        when(skillQueries.resolveVersionById(eq(fixture.versionId()), eq(owner), anyMap(), eq(Set.of())))
                .thenAnswer(call -> {
                    verifying.countDown();
                    awaitLatch(commitIntake);
                    return fixture.resolved();
                });
        try (var workers = Executors.newFixedThreadPool(2)) {
            var receipt = workers.submit(() -> receive(fixture));
            try {
                awaitLatch(verifying);
                var deletion = workers.submit(() -> deleteNativeVersion(fixture));
                awaitTransactionLock();
                commitIntake.countDown();
                assertThat(receipt.get(10, TimeUnit.SECONDS).runId()).isEqualTo(fixture.event().runId());
                deletion.get(10, TimeUnit.SECONDS);
            } finally {
                commitIntake.countDown();
            }
        }
        assertThat(read(fixture.ref()).nativeState()).isEqualTo("DELETED");
        assertThat(intake.runEvents(fixture.credential().sourceKey(), fixture.event().runId())).hasSize(1);
    }

    @Test
    void intakeRejectsAFirstEventWhenNativeDeletionCommitsBeforeValidation() throws Exception {
        var fixture = intakeFixture();
        var deleted = new CountDownLatch(1);
        var commitDeletion = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var deletion = workers.submit(() -> new TransactionTemplate(transactions).executeWithoutResult(status -> {
                deleteNativeVersion(fixture);
                deleted.countDown();
                awaitLatch(commitDeletion);
            }));
            try {
                awaitLatch(deleted);
                var failed = workers.submit(() -> assertThatThrownBy(() -> receive(fixture))
                        .isInstanceOfSatisfying(GovernanceFailure.class, failure ->
                                assertThat(failure.reason()).isEqualTo(GovernanceFailure.Reason.RESOURCE_UNAVAILABLE)));
                awaitTransactionLock();
                commitDeletion.countDown();
                deletion.get(10, TimeUnit.SECONDS);
                failed.get(10, TimeUnit.SECONDS);
            } finally {
                commitDeletion.countDown();
            }
        }
        assertThat(intake.runEvents(fixture.credential().sourceKey(), fixture.event().runId())).isEmpty();
        assertThatThrownBy(() -> read(fixture.ref())).hasMessage("error.catalog.unavailable");
    }

    private void awaitTransactionLock() {
        await().atMost(Duration.ofSeconds(4)).until(() -> jdbc.queryForObject("""
                SELECT count(*) FROM pg_locks WHERE locktype = 'transactionid' AND NOT granted
                """, Long.class) > 0);
    }

    private IntakeFixture intakeFixture() throws Exception {
        long skillId = skill(owner, "PRIVATE");
        var ref = revisionOf(skillId);
        long versionId = Long.parseLong(ref.immutableVersionId());
        String sha = "ab".repeat(32);
        String fingerprint = SkillFingerprint.compute(List.of(new SkillFingerprint.FileHash("SKILL.md", sha)));
        jdbc.update("""
                INSERT INTO skill_file (version_id, file_path, file_size, sha256, storage_key)
                VALUES (?, 'SKILL.md', 20, ?, 'fixture-key')
                """, versionId, sha);
        var resolved = new SkillQueryService.ResolvedVersionDTO(
                skillId, namespace, "same-coordinate", "v1", versionId, fingerprint, null, null);
        when(skillQueries.resolveVersionById(eq(versionId), eq(owner), anyMap(), eq(Set.of()))).thenReturn(resolved);
        var sourceId = UUID.randomUUID().toString();
        var runVersion = new RunEvent.VersionRef(
                new RunEvent.AssetRef(ref.assetRef().registryId(), RunEvent.AssetType.SKILL, ref.assetRef().stableId()),
                ref.immutableVersionId());
        long sourceKey = jdbc.queryForObject("""
                INSERT INTO governance_ingest_source (source_id, registry_id, namespace_id, registered_namespace,
                    enabled, classification, max_evidence, supports_pause, allowed_versions)
                VALUES (?, ?, ?, ?, TRUE, 'L1', 'RUNTIME_OBSERVED', FALSE, ?::jsonb) RETURNING id
                """, Long.class, sourceId, ref.assetRef().registryId(), namespaceId, namespace,
                mapper.writeValueAsString(List.of(runVersion)));
        jdbc.update("INSERT INTO governance_source_catalog_acl VALUES (?, ?)", sourceKey, owner);
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        var credential = new Credential(sourceKey, UUID.randomUUID().toString(), now.plusSeconds(60), null);
        String hash = sourceId.replace("-", "").repeat(2);
        intake.rotateCredential(credential, hash, now);
        var event = new RunEvent(1, "first", "intake-delete", 1, RunEvent.Type.STARTED, now, "1",
                runVersion, namespace, "v1", RunEvent.Evidence.RUNTIME_OBSERVED, null, null, null,
                fingerprint, null, null, null, null, null);
        return new IntakeFixture(ref, skillId, versionId, credential, hash, event, resolved);
    }

    private GovernanceIngestRepository.Receipt receive(IntakeFixture fixture) {
        return receiver.receive(fixture.credential(), fixture.hash(), fixture.event(), "synthetic-intake");
    }

    private void deleteNativeVersion(IntakeFixture fixture) {
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            jdbc.update("UPDATE skill SET latest_version_id = NULL WHERE id = ?", fixture.skillId());
            jdbc.update("DELETE FROM skill_file WHERE version_id = ?", fixture.versionId());
            jdbc.update("DELETE FROM skill_version WHERE id = ?", fixture.versionId());
        });
    }

    private record IntakeFixture(VersionRef ref, long skillId, long versionId, Credential credential,
                                 String hash, RunEvent event, SkillQueryService.ResolvedVersionDTO resolved) {}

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

    @Test
    void workflowsShareAnExactSkillWithContractsToolAndHumanConfirmation() {
        reviewSpace("shared-workflows");
        VersionRef child = revisionOf(skill(owner, "PUBLIC"));
        var contractFields = new Contract("Check files", "File index", "Categories", "All indexed", "Review queue");
        Draft contract = register(Type.contract, new DescriptorRequest("Contract", null, contractFields), List.of());
        Draft tool = register(Type.tool, new DescriptorRequest("Tool"), List.of());
        approve(contract);
        approve(tool);

        var workflow = new Workflow("Sort files", owner, "New file", "classify", List.of(
                new Step("classify", "skill", List.of(), false, "Send to review"),
                new Step("confirm", "manual", List.of("classify"), true, "Return to author")));
        var edges = List.of(
                new EdgeRequest(child, Kind.entry, true, "child", "classify", null),
                new EdgeRequest(contract.versionRef(), Kind.consumes, true, "input", "classify", null),
                new EdgeRequest(contract.versionRef(), Kind.produces, true, "output", "confirm", null),
                new EdgeRequest(tool.versionRef(), Kind.uses_tool, true, "tool", "classify", null));
        var definition = new DescriptorRequest("Workflow", workflow, null);
        Draft one = register(Type.workflow, definition, edges);
        Draft two = register(Type.workflow, definition, edges);
        jdbc.update("UPDATE governance_asset_version SET descriptor_description = ? WHERE immutable_version_id = ?",
                "Edited by W2", two.versionRef().immutableVersionId());
        assertThat(approve(one).version().descriptor().workflow()).isEqualTo(workflow);
        assertThat(approve(two).version().descriptor()).isEqualTo(new Descriptor("Edited by W2", workflow, null));
        assertThat(read(contract.versionRef()).descriptor().contract()).isEqualTo(contractFields);
        for (Draft draft : List.of(one, two)) {
            var linked = connected(draft.versionRef(), false, owner, 1);
            assertThat(linked.total()).isEqualTo(3);
            assertThat(linked.items().stream().filter(item -> item.versionRef().equals(child)))
                    .singleElement().satisfies(item -> assertThat(item.edges()).singleElement().satisfies(edge -> {
                        assertThat(edge.kind()).isEqualTo(Kind.entry);
                        assertThat(edge.role()).isEqualTo("child");
                        assertThat(edge.stepId()).isEqualTo("classify");
                    }));
        }
        assertThat(connected(child, true, owner, 1).items()).extracting(RelatedVersion::versionRef)
                .containsExactlyInAnyOrder(one.versionRef(), two.versionRef());
        assertThat(catalog.summary(principal(owner), filters(null, null)).byType()).containsEntry("skill", 1L);

        var cyclicSteps = new Workflow("Sort files", owner, "New file", "classify", List.of(
                workflow.steps().getFirst(), new Step("confirm", "manual", List.of("audit"), true, "Return"),
                new Step("audit", "manual", List.of("confirm"), false, "Return")));
        Draft invalid = register(Type.workflow, new DescriptorRequest("Workflow", cyclicSteps, null), edges);
        assertThatThrownBy(() -> submit(invalid)).hasMessage("error.request.conflict");
        assertThat(read(invalid.versionRef()).governanceState()).isEqualTo(State.draft);
    }

    @Test
    void fixedHistoryDiffAndNativeSuiteMembershipFollowExactVersionsAndAcl() {
        reviewSpace("history");
        long skillId = skill(owner, "PUBLIC");
        VersionRef original = revisionOf(skillId);
        Draft workflow = approve(register(Type.agent, new DescriptorRequest("Before"), List.of(
                new EdgeRequest(original, Kind.invokes, false, "child", null, "Original label")))).version();
        long nextNative = jdbc.queryForObject("""
                INSERT INTO skill_version (skill_id, version, status, download_ready, created_by)
                VALUES (?, 'v2', 'PUBLISHED', TRUE, ?) RETURNING id
                """, Long.class, skillId, owner);
        jdbc.update("UPDATE skill SET latest_version_id = ?, slug = 'renamed', display_name = 'Renamed' WHERE id = ?",
                nextNative, skillId);
        var nextRef = new VersionRef(original.assetRef(), Long.toString(nextNative));
        var ref = workflow.versionRef();
        Draft next = catalog.addVersion(principal(owner), Type.agent, ref.assetRef().stableId(),
                new VersionRequest("v2", null, new DescriptorRequest("After"),
                        List.of(new EdgeRequest(nextRef, Kind.invokes, false, "child", null, null))));
        var diff = catalog.diff(principal(owner), Type.agent, ref.assetRef().stableId(),
                next.versionRef().immutableVersionId(), ref.immutableVersionId());
        assertThat(diff.before().descriptor().description()).isEqualTo("Before");
        assertThat(diff.before().governanceState()).isEqualTo(State.approved);
        assertThat(pointer(ref)).isEqualTo(ref);
        assertThat(diff.removedEdges()).extracting(Edge::to).containsExactly(original);
        assertThat(diff.addedEdges()).extracting(Edge::to).containsExactly(nextRef);
        assertThat(connected(ref, false, owner, 1).items()).singleElement().satisfies(item -> {
            assertThat(item.versionRef()).isEqualTo(original);
            assertThat(item.resolvedVersion()).isEqualTo("v1");
            assertThat(item.name()).isEqualTo("Renamed");
            assertThat(item.ownerId()).isEqualTo(owner);
        });

        long suiteId = jdbc.queryForObject("""
                INSERT INTO skill_suite (namespace_id, slug, display_name, created_by)
                VALUES (?, 'fixed-suite', 'Fixed Suite', ?) RETURNING id
                """, Long.class, namespaceId, owner);
        VersionRef oldSuite = nativeSuiteVersion(suiteId, original, "v1", "PRIVATE");
        VersionRef newSuite = nativeSuiteVersion(suiteId, nextRef, "v2", "PUBLIC");
        jdbc.update("UPDATE skill_suite SET latest_version_id = ? WHERE id = ?",
                Long.parseLong(newSuite.immutableVersionId()), suiteId);
        assertThat(connected(oldSuite, false, owner, 1).items()).singleElement().satisfies(item -> {
            assertThat(item.versionRef()).isEqualTo(original);
            assertThat(item.edges()).extracting(Edge::kind).containsExactlyInAnyOrder(Kind.entry, Kind.member);
        });
        assertThat(connected(original, true, outsider, 1).total()).isZero();
        assertThat(connected(nextRef, true, outsider, 1).items()).extracting(RelatedVersion::versionRef)
                .containsExactly(newSuite);

        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            jdbc.update("DELETE FROM skill_version WHERE id = ?", Long.parseLong(original.immutableVersionId()));
            status.setRollbackOnly();
        });
        assertThat(read(original).nativeState()).isEqualTo("PUBLISHED");
        jdbc.update("DELETE FROM skill_version WHERE id = ?", Long.parseLong(original.immutableVersionId()));
        assertThat(connected(oldSuite, false, owner, 1).items()).singleElement().satisfies(item -> {
            assertThat(item.versionRef()).isEqualTo(original);
            assertThat(item.edges()).extracting(Edge::kind).containsExactlyInAnyOrder(Kind.entry, Kind.member);
        });
        assertThat(read(ref).edges()).extracting(Edge::to).containsExactly(original);
        assertThat(connected(original, true, owner, 1).items()).extracting(RelatedVersion::versionRef)
                .containsExactlyInAnyOrder(ref, oldSuite);
        var deleted = read(original);
        assertThat(deleted.nativeState()).isEqualTo("DELETED");
        assertThat(deleted.resolvedVersion()).isEqualTo("v1");
        assertThat(deleted.sourceSnapshot()).isEqualTo(new SourceSnapshot(null, null, null));
        assertThat(deleted.testEvidenceRefs()).isEmpty();
        assertThat(deleted.descriptor()).isNull();
        assertThat(connected(ref, false, peer, 1).items()).isEmpty();
        assertThatThrownBy(() -> connected(original, true, outsider, 1)).hasMessage("error.catalog.unavailable");
        assertThat(trusted.verify(original, namespace, "v1", owner, null)).isEmpty();

        jdbc.update("UPDATE skill SET latest_version_id = NULL WHERE id = ?", skillId);
        jdbc.update("DELETE FROM skill_version WHERE skill_id = ?", skillId);
        jdbc.update("DELETE FROM skill WHERE id = ?", skillId);
        assertThat(read(original).nativeState()).isEqualTo("DELETED");
        assertThat(connected(original, true, owner, 1).items()).extracting(RelatedVersion::versionRef)
                .containsExactlyInAnyOrder(ref, oldSuite);
        assertThatThrownBy(() -> connected(original, true, peer, 1)).hasMessage("error.catalog.unavailable");
    }

    @Test
    void approvalUsesNativeSuiteAvailabilityWithoutWritingNativeStates() {
        reviewSpace("native-suite");
        var member = revisionOf(skill(owner, "PUBLIC"));
        long suiteId = jdbc.queryForObject("""
                INSERT INTO skill_suite (namespace_id, slug, display_name, created_by)
                VALUES (?, 'governance-suite', 'Governance Suite', ?) RETURNING id
                """, Long.class, namespaceId, owner);
        var suite = nativeSuiteVersion(suiteId, member, "v1", "PUBLIC");
        var edge = new EdgeRequest(suite, Kind.requires, true, "suite", null, null);
        var approved = approve(register(Type.agent, new DescriptorRequest("Uses suite"), List.of(edge)));
        assertThat(approved.version().governanceState()).isEqualTo(State.approved);
        assertThat(connected(approved.version().versionRef(), false, owner, 2).items())
                .extracting(RelatedVersion::versionRef).containsExactly(suite, member);
        jdbc.update("UPDATE skill_version SET download_ready = false WHERE id = ?",
                Long.parseLong(member.immutableVersionId()));
        var pending = submit(register(Type.agent, new DescriptorRequest("Also uses suite"), List.of(edge)));
        assertThatThrownBy(() -> review(pending, Decision.APPROVE, REVIEWER)).hasMessage("error.request.conflict");
        assertThat(pointer(pending.versionRef())).isNull();
        assertThat(read(suite).nativeState()).isEqualTo("PUBLISHED");
        assertThat(read(suite).governanceState()).isEqualTo(State.ungoverned);
    }

    @Test
    void upgradesStoredW2DescriptionWithoutChangingItsRevision() throws Exception {
        try (var connection = POSTGRES.createConnection(""); var sql = connection.createStatement()) {
            sql.execute("CREATE DATABASE catalog_upgrade");
        }
        String jdbcUrl = POSTGRES.getJdbcUrl().replace("/" + POSTGRES.getDatabaseName(), "/catalog_upgrade");
        var dataSource = new DriverManagerDataSource(jdbcUrl, POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).target("131").load().migrate();
        var old = new JdbcTemplate(dataSource);
        old.update("INSERT INTO user_account (id, display_name) VALUES ('migration-owner', 'Synthetic owner')");
        long ns = old.queryForObject("""
                INSERT INTO namespace (slug, display_name, type, created_by)
                VALUES ('t03-upgrade', 'Synthetic space', 'TEAM', 'migration-owner') RETURNING id
                """, Long.class);
        old.update("""
                INSERT INTO governance_asset
                    (registry_id, asset_type, stable_id, namespace_id, name, risk, visibility, source_mode,
                     authority_id, creator_id, owner_id)
                VALUES ('catalog-demo', 'workflow', 'old-workflow', ?, 'Old workflow', 'low', 'PRIVATE',
                        'descriptor', 'catalog-demo', 'migration-owner', 'migration-owner')
                """, ns);
        old.update("""
                INSERT INTO governance_asset_version
                    (registry_id, asset_type, stable_id, immutable_version_id, resolved_version,
                     descriptor_description, revision, creator_id)
                VALUES ('catalog-demo', 'workflow', 'old-workflow', 'old-version', 'v1',
                        'Description from W2', 7, 'migration-owner')
                """);

        assertThat(Flyway.configure().dataSource(dataSource).target("132").load().migrate().migrationsExecuted)
                .isEqualTo(1);
        assertThat(old.queryForMap("""
                SELECT descriptor_description, descriptor_definition, revision, governance_state
                FROM governance_asset_version WHERE immutable_version_id = 'old-version'
                """)).containsEntry("descriptor_description", "Description from W2")
                .containsEntry("descriptor_definition", null).containsEntry("revision", 7L)
                .containsEntry("governance_state", "draft");
        assertThat(old.queryForObject("SELECT count(*) FROM governance_asset_version_edge", Long.class)).isZero();
    }

    @Test
    void hiddenIntermediateDoesNotAffectGraphResultsOrTruncationAndRequiredFailuresAreSafe() {
        reviewSpace("required-deps");
        VersionRef publicChild = revisionOf(skill(owner, "PUBLIC"));
        VersionRef privateChild = revisionOf(skill(peer, "PRIVATE"));
        Draft hidden = catalog.register(principal(owner), descriptor(Type.agent)).version();
        var hiddenRef = hidden.versionRef();
        catalog.editVersion(principal(owner), Type.agent, hiddenRef.assetRef().stableId(), hiddenRef.immutableVersionId(),
                new EditRequest(1L, new VersionRequest("v1", null, new DescriptorRequest("Hidden"),
                        List.of(new EdgeRequest(publicChild, Kind.references, false, "note", null, null)))));
        var visible = register(Type.agent, new DescriptorRequest("Visible indirect"), List.of(
                new EdgeRequest(hiddenRef, Kind.references, false, "note", null, null)));
        var before = connected(publicChild, true, REVIEWER, 1);
        assertThat(before.total()).isZero();
        assertThat(before.truncated()).isFalse();
        assertThat(connected(publicChild, true, REVIEWER, 5).items()).isEmpty();
        assertThat(connected(publicChild, true, owner, 1).truncated()).isTrue();
        assertThat(connected(publicChild, true, owner, 5).items()).extracting(RelatedVersion::versionRef)
                .containsExactly(hiddenRef, visible.versionRef());

        assertThatThrownBy(() -> connected(hiddenRef, true, REVIEWER, 1)).hasMessage("error.catalog.unavailable");
        for (VersionRef target : List.of(privateChild,
                new VersionRef(publicChild.assetRef(), "missing"), publicChild)) {
            if (target.equals(publicChild)) {
                jdbc.update("UPDATE skill_version SET download_ready = false WHERE id = ?",
                        Long.parseLong(target.immutableVersionId()));
            }
            var candidate = submit(register(Type.agent, new DescriptorRequest("Requires Skill"),
                    List.of(new EdgeRequest(target, Kind.requires, true, "child", null, null))));
            assertThatThrownBy(() -> review(candidate, Decision.APPROVE, REVIEWER)).hasMessage("error.request.conflict");
            assertThat(read(candidate.versionRef()).governanceState()).isEqualTo(State.pending);
            assertThat(pointer(candidate.versionRef())).isNull();
        }
        assertThat(auditCount("GOVERNANCE_VERSION_APPROVED")).isZero();
    }

    @Test
    void editingVisibleRelationsKeepsAnInvisibleRequiredDependency() {
        reviewSpace("hidden-edit");
        var publicChild = revisionOf(skill(owner, "PUBLIC"));
        long originalNamespace = namespaceId;
        namespaceId = jdbc.queryForObject("""
                INSERT INTO namespace (slug, display_name, type) VALUES ('hidden-targets', 'Hidden targets', 'TEAM') RETURNING id
                """, Long.class);
        var privateChild = revisionOf(skill(peer, "PRIVATE"));
        namespaceId = originalNamespace;
        var draft = register(Type.agent, new DescriptorRequest("Initial"), List.of(
                new EdgeRequest(publicChild, Kind.references, false, "note", null, null),
                new EdgeRequest(privateChild, Kind.requires, true, "required", null, null)));
        var ref = draft.versionRef();
        assertThat(draft.edges()).extracting(Edge::to).containsExactly(publicChild);
        var edited = catalog.editVersion(principal(owner), Type.agent, ref.assetRef().stableId(), ref.immutableVersionId(),
                new EditRequest(draft.revision(), new VersionRequest("v1", null, new DescriptorRequest("Revised"),
                        List.of(new EdgeRequest(publicChild, Kind.references, false, "updated", null, null)))));
        assertThat(edited.edges()).extracting(Edge::role).containsExactly("updated");
        var pending = submit(edited);
        assertThatThrownBy(() -> review(pending, Decision.APPROVE, REVIEWER)).hasMessage("error.request.conflict");
        assertThat(read(ref).governanceState()).isEqualTo(State.pending);
    }

    @Test
    void supersedingApprovalKeepsAnExactVersionVerifiableUntilDisabled() {
        reviewSpace("pinned-intake");
        var first = approve(register(Type.agent, new DescriptorRequest("First"), List.of())).version();
        var ref = first.versionRef();
        var second = approve(catalog.addVersion(principal(owner), Type.agent, ref.assetRef().stableId(),
                new VersionRequest("v2", null, new DescriptorRequest("Second")))).version();
        assertThat(pointer(ref)).isEqualTo(second.versionRef());
        assertThat(trusted.verify(ref, namespace, "v1", owner, null)).isPresent();
        assertThat(trusted.verify(ref, namespace, "v1", outsider, null)).isEmpty();
        review(first, Decision.DISABLE, REVIEWER);
        assertThat(trusted.verify(ref, namespace, "v1", owner, null)).isEmpty();
        assertThat(pointer(ref)).isEqualTo(second.versionRef());
    }

    @Test
    void secondApprovalReadsCommittedGraphAfterWaitingOnPostgresLock() throws Exception {
        reviewSpace("cycle-a");
        var firstDraft = register(Type.agent, new DescriptorRequest("First"), List.of());
        long firstNamespace = namespaceId;
        namespaceId = jdbc.queryForObject("""
                INSERT INTO namespace (slug, display_name, type, created_by)
                VALUES ('cycle-b', 'Cycle B', 'TEAM', ?) RETURNING id
                """, Long.class, owner);
        jdbc.update("INSERT INTO namespace_member (namespace_id, user_id, role) VALUES (?, ?, 'OWNER')", namespaceId, owner);
        reviewSpace("cycle-b");
        var second = submit(register(Type.agent, new DescriptorRequest("Second"), List.of(
                new EdgeRequest(firstDraft.versionRef(), Kind.invokes, false, "optional", null, null))));
        namespaceId = firstNamespace;
        namespace = "cycle-a";
        var first = submit(catalog.editVersion(principal(owner), Type.agent, firstDraft.versionRef().assetRef().stableId(),
                firstDraft.versionRef().immutableVersionId(), new EditRequest(1L, new VersionRequest(
                        "v1", null, new DescriptorRequest("First"), List.of(new EdgeRequest(
                                second.versionRef(), Kind.invokes, false, "optional", null, null))))));

        var approvedButUncommitted = new CountDownLatch(1);
        var releaseFirst = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var winner = workers.submit(() -> new TransactionTemplate(transactions).execute(status -> {
                var result = review(first, Decision.APPROVE, REVIEWER);
                approvedButUncommitted.countDown();
                awaitLatch(releaseFirst);
                return result;
            }));
            try {
                awaitLatch(approvedButUncommitted);
                var loser = workers.submit(() -> assertThatThrownBy(() -> review(second, Decision.APPROVE, REVIEWER))
                        .hasMessage("error.request.conflict"));
                await().atMost(Duration.ofSeconds(4)).until(() -> jdbc.queryForObject("""
                        SELECT count(*) FROM pg_locks WHERE locktype = 'advisory' AND NOT granted
                        """, Long.class) > 0);
                releaseFirst.countDown();
                assertThat(winner.get(10, TimeUnit.SECONDS).approvedVersionRef()).isEqualTo(first.versionRef());
                loser.get(10, TimeUnit.SECONDS);
            } finally {
                releaseFirst.countDown();
            }
        }
        assertThat(pointer(second.versionRef())).isNull();
        assertThat(read(second.versionRef()).governanceState()).isEqualTo(State.pending);
        assertThat(auditCount("GOVERNANCE_VERSION_APPROVED")).isEqualTo(1);
    }

    @Test
    void reviewStatePointerAndAuditCommitOrRollBackTogether() {
        reviewSpace("lifecycle");
        var pending = submit(register(Type.agent, new DescriptorRequest("First"), List.of()));
        assertThatThrownBy(() -> review(pending, Decision.APPROVE, owner)).hasMessage("error.catalog.forbidden");
        assertThat(read(pending.versionRef())).isEqualTo(pending);
        assertThat(auditCount("GOVERNANCE_VERSION_APPROVED")).isZero();
        var returned = review(pending, Decision.RETURN, REVIEWER).version();
        assertThat(returned.governanceState()).isEqualTo(State.draft);
        assertThatThrownBy(() -> submit(pending)).hasMessage("error.request.conflict");
        var old = approve(returned).version();
        var ref = old.versionRef();
        assertThat(trusted.verify(ref, namespace, "v1", owner, null)).isPresent();
        var newer = submit(catalog.addVersion(principal(owner), Type.agent, ref.assetRef().stableId(),
                new VersionRequest("v2", null, new DescriptorRequest("Second"))));

        doAnswer(invocation -> {
            invocation.callRealMethod();
            throw new IllegalStateException("synthetic approval failure");
        }).when(audit).record(eq(REVIEWER), eq("GOVERNANCE_VERSION_APPROVED"), anyString(), isNull(),
                isNull(), isNull(), isNull(), contains(newer.versionRef().immutableVersionId()));
        assertThatThrownBy(() -> review(newer, Decision.APPROVE, REVIEWER)).hasMessage("synthetic approval failure");
        assertThat(pointer(ref)).isEqualTo(ref);
        assertThat(read(newer.versionRef())).isEqualTo(newer);
        assertThat(auditCount("GOVERNANCE_VERSION_APPROVED")).isEqualTo(1);

        var disabled = review(old, Decision.DISABLE, REVIEWER);
        assertThat(disabled.version().governanceState()).isEqualTo(State.disabled);
        assertThat(disabled.approvedVersionRef()).isNull();
        assertThat(trusted.verify(ref, namespace, "v1", owner, null)).isEmpty();
        assertThat(review(disabled.version(), Decision.ARCHIVE, REVIEWER).version().governanceState())
                .isEqualTo(State.archived);
        assertThat(read(ref).descriptor().description()).isEqualTo("First");
        assertThat(auditCount("GOVERNANCE_VERSION_DISABLED")).isEqualTo(1);
        assertThat(auditCount("GOVERNANCE_VERSION_ARCHIVED")).isEqualTo(1);
    }

    @Test
    void approvalChecksTheCandidateExternalRevisionAgainstLockedTrustedEvidence() {
        reviewSpace("external-proof");
        var registration = external("revision-1");
        var first = submit(catalog.register(principal(owner), new RegisterRequest(registration.assetType(),
                registration.namespace(), registration.name(), registration.businessCategory(), registration.risk(),
                Visibility.NAMESPACE_ONLY, registration.sourceMode(), registration.authorityId(),
                registration.externalAssetId(), registration.version())).version());
        var ref = first.versionRef();
        assertThatThrownBy(() -> review(first, Decision.APPROVE, REVIEWER)).hasMessage("error.request.conflict");
        jdbc.update("""
                INSERT INTO governance_catalog_observation
                    (registry_id, asset_type, stable_id, authority_id, external_asset_id, outcome, observed_revision, checked_at)
                VALUES (?, 'knowledge', ?, 'demo-source', ?, 'OBSERVED', 'revision-1', CURRENT_TIMESTAMP)
                """, ref.assetRef().registryId(), ref.assetRef().stableId(), registration.externalAssetId());
        assertThat(review(first, Decision.APPROVE, REVIEWER).approvedVersionRef()).isEqualTo(ref);

        var second = submit(catalog.addVersion(principal(owner), Type.knowledge, ref.assetRef().stableId(),
                new VersionRequest("v2", "revision-2", null)));
        assertThatThrownBy(() -> review(second, Decision.APPROVE, REVIEWER)).hasMessage("error.request.conflict");
        assertThat(pointer(ref)).isEqualTo(ref);
        jdbc.update("UPDATE governance_catalog_observation SET observed_revision = 'revision-2' WHERE stable_id = ?",
                ref.assetRef().stableId());
        assertThat(catalog.asset(principal(owner), Type.knowledge, ref.assetRef().stableId()).sourceHealth().state())
                .isEqualTo(HealthState.drifted);
        assertThat(review(second, Decision.APPROVE, REVIEWER).approvedVersionRef()).isEqualTo(second.versionRef());
        assertThat(read(ref).governanceState()).isEqualTo(State.approved);
        assertThat(read(ref).sourceSnapshot().externalRevision()).isEqualTo("revision-1");
        assertThat(auditCount("GOVERNANCE_VERSION_APPROVED")).isEqualTo(2);
    }

    private void reviewSpace(String slug) {
        jdbc.update("UPDATE namespace SET slug = ? WHERE id = ?", slug, namespaceId);
        namespace = slug;
        jdbc.update("INSERT INTO user_account (id, display_name) VALUES (?, 'Reviewer') ON CONFLICT DO NOTHING", REVIEWER);
        jdbc.update("INSERT INTO namespace_member (namespace_id, user_id, role) VALUES (?, ?, 'MEMBER')",
                namespaceId, REVIEWER);
    }

    private Draft register(Type type, DescriptorRequest descriptor, List<EdgeRequest> edges) {
        return catalog.register(principal(owner), new RegisterRequest(type, namespace, "Synthetic asset", "demo",
                Risk.low, Visibility.NAMESPACE_ONLY, SourceMode.descriptor, null, null,
                new VersionRequest("v1", null, descriptor, edges))).version();
    }

    private Draft submit(Draft version) {
        var ref = version.versionRef();
        return catalog.submit(principal(owner), ref.assetRef().assetType(), ref.assetRef().stableId(),
                ref.immutableVersionId(), new SubmitRequest(version.revision()));
    }

    private ReviewResult approve(Draft draft) {
        return review(submit(draft), Decision.APPROVE, REVIEWER);
    }

    private ReviewResult review(Draft draft, Decision decision, String actor) {
        var ref = draft.versionRef();
        return catalog.review(principal(actor), ref.assetRef().assetType(), ref.assetRef().stableId(),
                ref.immutableVersionId(), new ReviewRequest(draft.revision(), decision));
    }

    private Draft read(VersionRef ref) {
        return catalog.version(principal(owner), ref.assetRef().assetType(), ref.assetRef().stableId(),
                ref.immutableVersionId());
    }

    private VersionRef pointer(VersionRef ref) {
        return catalog.asset(principal(owner), ref.assetRef().assetType(), ref.assetRef().stableId()).approvedVersionRef();
    }

    private RelationPage connected(VersionRef ref, boolean reverse, String actor, int depth) {
        return catalog.relations(principal(actor), ref.assetRef().assetType(), ref.assetRef().stableId(),
                ref.immutableVersionId(), reverse, depth, 0, 20);
    }

    private VersionRef revisionOf(long skillId) {
        var version = jdbc.queryForObject("SELECT latest_version_id FROM skill WHERE id = ?", Long.class, skillId);
        return new VersionRef(ref(Type.skill, skillId), version.toString());
    }

    private VersionRef nativeSuiteVersion(long suiteId, VersionRef member, String label, String visibility) {
        long version = jdbc.queryForObject("""
                INSERT INTO skill_suite_version (suite_id, version, display_name, visibility, status, created_by)
                VALUES (?, ?, 'Fixed Suite', ?, 'PUBLISHED', ?) RETURNING id
                """, Long.class, suiteId, label, visibility, owner);
        jdbc.update("""
                INSERT INTO skill_suite_version_member
                    (suite_version_id, skill_id, skill_version_id, position, entry, namespace_slug_snapshot,
                     skill_slug_snapshot, skill_version_snapshot, fingerprint_snapshot)
                VALUES (?, ?, ?, 0, true, ?, 'renamed', ?, 'synthetic-fingerprint')
                """, version, Long.parseLong(member.assetRef().stableId()), Long.parseLong(member.immutableVersionId()),
                namespace, label);
        return new VersionRef(ref(Type.suite, suiteId), Long.toString(version));
    }

    private long auditCount(String action) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM audit_log log
                JOIN governance_asset a ON a.stable_id = CAST(log.detail_json AS jsonb)->>'stableId'
                WHERE log.actor_user_id = ? AND log.action = ? AND a.creator_id = ?
                """, Long.class, REVIEWER, action, owner);
    }

    private void awaitLatch(CountDownLatch latch) {
        try {
            assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(interrupted);
        }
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
