package com.iflytek.skillhub.controller.governance.ingest;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.iflytek.skillhub.auth.rbac.PlatformPrincipal;
import com.iflytek.skillhub.domain.audit.AuditLog;
import com.iflytek.skillhub.domain.audit.AuditLogRepository;
import com.iflytek.skillhub.domain.audit.AuditLogService;
import com.iflytek.skillhub.domain.governance.ingest.GovernanceIngestRepository;
import com.iflytek.skillhub.domain.governance.ingest.GovernanceIngestVersionAuthority;
import com.iflytek.skillhub.domain.governance.ingest.RunEvent.AssetRef;
import com.iflytek.skillhub.domain.governance.ingest.RunEvent.AssetType;
import com.iflytek.skillhub.domain.governance.ingest.RunEvent.VersionRef;
import com.iflytek.skillhub.domain.governance.ingest.GovernanceSource;
import com.iflytek.skillhub.dto.ApiResponseFactory;
import com.iflytek.skillhub.filter.RequestIdFilter;
import com.iflytek.skillhub.infra.jpa.JdbcGovernanceIngestRepository;
import com.iflytek.skillhub.observability.RequestIdAccessor;
import com.iflytek.skillhub.repository.GovernanceIngestHealthQueryRepository;
import com.iflytek.skillhub.service.governance.ingest.GovernanceIngestConfig;
import com.iflytek.skillhub.service.governance.ingest.GovernanceReceiver;
import com.iflytek.skillhub.service.governance.ingest.GovernanceSources;
import com.iflytek.skillhub.service.governance.ingest.SourceToken;
import com.iflytek.skillhub.support.PostgresTestImage;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.annotation.Order;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import org.testcontainers.containers.Network;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.sql.DataSource;
import java.io.IOException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Verifies the receiver against a disposable PostgreSQL server and the real intake filter chain. */
@SpringJUnitWebConfig(GovernanceIngestPostgresTest.TestConfig.class)
@TestPropertySource(properties = {
        "skillhub.governance.registry-id=fixture",
        "skillhub.governance.ingest.enabled=true",
        "skillhub.governance.ingest.max-body-bytes=1024",
        "skillhub.governance.ingest.requests-per-minute=16"
})
@Testcontainers
class GovernanceIngestPostgresTest {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(PostgresTestImage.name())
            .withNetwork(Network.newNetwork());

    private static final String EVENTS = GovernanceIngestSecurity.PATH;
    private static final String SOURCES = "/api/v1/governance/sources";
    private static final Instant NOW = Instant.parse("2026-11-30T10:00:00.123456789Z");

    @Autowired WebApplicationContext context;
    @Autowired RequestIdAccessor requestIds;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;
    @Autowired PlatformTransactionManager transactions;
    @Autowired GovernanceIngestRepository repository;
    @Autowired GovernanceReceiver receiver;
    @Autowired FixtureVersionAuthority authority;

    private MockMvc mvc;
    private String namespace;
    private String operator;
    private String sourceId;
    private String token;
    private String credentialId;
    private long sourceKey;

    @BeforeEach
    void setupSourceThroughHttp() throws Exception {
        var security = context.getBean("springSecurityFilterChain", FilterChainProxy.class);
        var servletBoundary = new FilterChainProxy(security.getFilterChains()) {
            @Override
            public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
                    throws IOException, ServletException {
                super.doFilter(request, response, (securedRequest, securedResponse) -> {
                    var http = (HttpServletRequest) securedRequest;
                    if ("POST".equals(http.getMethod()) && EVENTS.equals(http.getRequestURI())) {
                        assertThat(http.getHeader("Authorization")).isNull();
                        assertThat(http.getSession(false)).isNull();
                    }
                    chain.doFilter(securedRequest, securedResponse);
                });
            }
        };
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(new RequestIdFilter(requestIds),
                (request, response, chain) -> {
                    var http = (HttpServletRequest) request;
                    if ("chunked".equals(http.getHeader("Transfer-Encoding"))) {
                        chain.doFilter(new HttpServletRequestWrapper(http) {
                            @Override public long getContentLengthLong() { return -1; }
                        }, response);
                    } else {
                        chain.doFilter(request, response);
                    }
                })
                .apply(springSecurity(servletBoundary)).build();
        authority.reportable = true;
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        namespace = "fixture-" + suffix;
        operator = "operator-" + suffix;
        sourceId = "source-" + suffix;
        jdbc.update("INSERT INTO user_account (id, display_name) VALUES (?, ?)", operator, operator);
        long namespaceKey = jdbc.queryForObject("""
                INSERT INTO namespace (slug, display_name, type) VALUES (?, ?, 'TEAM') RETURNING id
                """, Long.class, namespace, namespace);
        jdbc.update("""
                INSERT INTO governance_source_operator
                    (registry_id, namespace_id, user_id, l1_allowed, max_evidence, supports_pause)
                VALUES ('fixture', ?, ?, true, 'RUNTIME_OBSERVED', true)
                """, namespaceKey, operator);
        String registration = """
                {"sourceId":"%s","namespace":"%s","classification":"L1","maxEvidence":"runtime_observed",
                 "supportsPause":true,"versions":[{"assetRef":{"registryId":"fixture","assetType":"skill","stableId":"101"},
                 "immutableVersionId":"201"}]}
                """.formatted(sourceId, namespace);
        JsonNode registered = data(mvc.perform(session(post(SOURCES)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(registration)).andExpect(status().isOk()));
        assertThat(registered.at("/source/enabled").asBoolean()).isFalse();
        assertThat(registered.path("connectionState").asText()).isEqualTo("NOT_CONNECTED");
        assertThat(registered.path("coverageRate").isNull()).isTrue();
        assertThat(registered.path("clientQueueDepth").isNull()).isTrue();

        JsonNode issued = data(mvc.perform(session(post(sourcePath() + "/credentials")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"expiresAt\":\"2026-12-01T10:00:00Z\"}"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store")));
        token = issued.path("token").asText();
        credentialId = issued.at("/credential/credentialId").asText();
        sourceKey = jdbc.queryForObject("SELECT id FROM governance_ingest_source WHERE source_id = ?", Long.class, sourceId);
        assertThat(jdbc.queryForObject("SELECT token_hash FROM governance_ingest_credential WHERE source_id = ?", String.class, sourceKey))
                .isEqualTo(SourceToken.hash(token));
    }

    @Test
    void namespaceRegistrationDelegationDoesNotGrantAnExistingPeerSource() throws Exception {
        String peer = operator + "-peer";
        String peerSource = sourceId + "-peer";
        String peerPath = SOURCES + "/" + peerSource;
        jdbc.update("INSERT INTO user_account (id, display_name) VALUES (?, ?)", peer, peer);
        jdbc.update("""
                INSERT INTO governance_source_operator
                    (registry_id, namespace_id, user_id, l1_allowed, max_evidence, supports_pause)
                SELECT 'fixture', id, ?, true, 'RUNTIME_OBSERVED', true FROM namespace WHERE slug = ?
                """, peer, namespace);
        var peerIdentity = authentication(auth(new PlatformPrincipal(peer, peer, null, null, "local", Set.of())));
        mvc.perform(post(SOURCES).with(peerIdentity).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sourceId":"%s","namespace":"%s","classification":"L1","maxEvidence":"runtime_observed",
                                 "supportsPause":true,"versions":[{"assetRef":{"registryId":"fixture","assetType":"skill","stableId":"101"},
                                 "immutableVersionId":"201"}]}
                                """.formatted(peerSource, namespace)))
                .andExpect(status().isOk());
        String expiration = "{\"expiresAt\":\"2026-12-01T10:00:00Z\"}";
        var issued = data(mvc.perform(post(peerPath + "/credentials").with(peerIdentity).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(expiration)).andExpect(status().isOk()));
        String peerCredentialId = issued.at("/credential/credentialId").asText();
        mvc.perform(patch(peerPath).with(peerIdentity).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"enabled\":true}")).andExpect(status().isOk());

        mvc.perform(session(get(SOURCES))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.items[0].sourceId").value(sourceId));
        mvc.perform(session(get(peerPath))).andExpect(status().isNotFound());
        mvc.perform(session(patch(peerPath)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"enabled\":false}")).andExpect(status().isNotFound());
        mvc.perform(session(post(peerPath + "/credentials")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(expiration)).andExpect(status().isNotFound());
        mvc.perform(session(post(peerPath + "/credentials/" + peerCredentialId + "/revoke")).with(csrf()))
                .andExpect(status().isNotFound());
        mvc.perform(get(peerPath).with(peerIdentity)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.source.enabled").value(true))
                .andExpect(jsonPath("$.data.credential.credentialId").value(peerCredentialId));
    }

    @Test
    void requestIdentityFromTheCallerIsExcludedFromReceiptsAndRejections() throws Exception {
        enable();
        String marker = "shg_" + "s".repeat(43);
        String started = event("evt-start", "run", 1, "started", "");
        var accepted = mvc.perform(post(EVENTS).header("X-Request-Id", marker).header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(started))
                .andExpect(status().isOk()).andReturn().getResponse();
        String requestId = accepted.getHeader("X-Request-Id");
        assertThat(requestId).isNotEqualTo(marker);
        assertThat(mapper.readTree(accepted.getContentAsByteArray()).path("requestId").asText()).isEqualTo(requestId);
        assertThat(jdbc.queryForObject("SELECT request_id FROM governance_run_event WHERE source_id = ?", String.class, sourceKey))
                .isEqualTo(requestId);
        var rejected = mvc.perform(post(EVENTS).header("X-Request-Id", marker).header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest()).andReturn().getResponse();
        assertThat(rejected.getHeader("X-Request-Id")).isNotEqualTo(marker);
        assertThat(rejected.getContentAsString()).doesNotContain(marker);
        assertThat(ledgerCount()).isEqualTo(1);
    }

    @Test
    void concurrentReceiptsCanonicalReplayAndBothUniqueKeys() throws Exception {
        enable();
        String started = event("evt-start", "run", 1, "started", "");
        CountDownLatch start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> {
                awaitLatch(start);
                return data(submit(started).andExpect(status().isOk()));
            });
            var second = pool.submit(() -> {
                awaitLatch(start);
                return data(submit(started).andExpect(status().isOk()));
            });
            start.countDown();
            assertThat(first.get(10, TimeUnit.SECONDS)).isEqualTo(second.get(10, TimeUnit.SECONDS));
        }
        JsonNode replay = data(submit(started.replace("02:10:01Z", "10:10:01+08:00")).andExpect(status().isOk()));
        assertThat(replay.path("eventId").asText()).isEqualTo("evt-start");
        assertThat(replay.path("sourceId").asText()).isEqualTo(sourceId);
        assertThat(replay.path("receivedAt").asText()).isEqualTo("2026-11-30T10:00:00.123456Z");
        submit(event("evt-start", "run", 2, "cancelled", "")).andExpect(status().isConflict());
        submit(event("evt-other", "run", 1, "cancelled", "")).andExpect(status().isConflict());
        assertThat(ledgerCount()).isEqualTo(1);
        assertThat(state("run")).isEqualTo("RUNNING");
        var health = health();
        assertThat(health.path("replayed").asInt()).isEqualTo(2);
        assertThat(health.at("/rejectedByReason/CONFLICT").asInt()).isEqualTo(2);
    }

    @Test
    void replayRebuildsLateAncestorsAndTerminalConflictWithoutSyntheticRoot() throws Exception {
        enable();
        String childLinks = ",\"rootRunId\":\"root\",\"parentRunId\":\"root\"";
        submit(event("child-end", "child", 2, "succeeded", childLinks)).andExpect(status().isOk());
        assertThat(state("child")).isEqualTo("PENDING_RECONCILIATION");
        assertThat(projectedCount()).isEqualTo(1);
        submit(event("child-start", "child", 1, "started", childLinks)).andExpect(status().isOk());
        assertThat(state("child")).isEqualTo("PENDING_RECONCILIATION");
        submit(event("root-start", "root", 1, "started", "")).andExpect(status().isOk());
        assertThat(state("child")).isEqualTo("SUCCEEDED");
        submit(event("child-other-end", "child", 3, "failed", childLinks)).andExpect(status().isOk());
        assertThat(state("child")).isEqualTo("CONFLICT");
        submit(event("reported", "only-reported", 1, "started", "").replace("runtime_observed", "self_reported"))
                .andExpect(status().isOk());
        assertThat(state("only-reported")).isEqualTo("UNKNOWN");

        jdbc.update("DELETE FROM governance_run_projection WHERE source_id = ?", sourceKey);
        receiver.rebuildRun(sourceKey, "child");
        receiver.rebuildRun(sourceKey, "only-reported");
        assertThat(state("child")).isEqualTo("PENDING_RECONCILIATION");
        receiver.rebuildRun(sourceKey, "root");
        assertThat(state("child")).isEqualTo("CONFLICT");
        assertThat(health().path("terminalConflicts").asInt()).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM governance_run_projection p
                JOIN governance_run_reconciled(?) r USING (run_id)
                WHERE p.source_id = ? AND root_run_id IS NULL
                    AND r.work_eligible
                """, Long.class, sourceKey, sourceKey)).isEqualTo(1);
    }

    @Test
    void keepsMissingAndInconsistentParentsPendingAndRejectsKnownCycle() throws Exception {
        enable();
        submit(event("a", "a", 1, "started", ",\"rootRunId\":\"root\",\"parentRunId\":\"b\""))
                .andExpect(status().isOk());
        submit(event("b", "b", 1, "started", ",\"rootRunId\":\"root\",\"parentRunId\":\"a\""))
                .andExpect(status().isBadRequest());
        submit(event("b", "b", 1, "started", "")).andExpect(status().isOk());
        assertThat(state("a")).isEqualTo("PENDING_RECONCILIATION");
        submit(event("c", "c", 1, "started", ",\"rootRunId\":\"root\",\"parentRunId\":\"b\""))
                .andExpect(status().isNotFound());
        assertThat(health().path("pendingReconciliation").asInt()).isEqualTo(1);
    }

    @Test
    void checksCurrentAuthorizationBeforeGivingAnyReceipt() throws Exception {
        String started = event("evt-start", "run", 1, "started", "");
        submit(started).andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("SOURCE_DISABLED"));
        enable();
        mvc.perform(session(post(EVENTS)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(started))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.errorCode").value("UNAUTHENTICATED"));
        mvc.perform(post(EVENTS).header("Authorization", "Bearer sk_ordinary_account_token")
                        .contentType(MediaType.APPLICATION_JSON).content(started))
                .andExpect(status().isUnauthorized());
        mvc.perform(post(EVENTS + "/other").contentType(MediaType.APPLICATION_JSON).content(started))
                .andExpect(status().isForbidden());
        submit(started).andExpect(status().isOk());
        submit(started.replace("\"fixture\"", "\"other-registry\"")).andExpect(status().isNotFound());
        submit(started.replace(namespace, "different-namespace")).andExpect(status().isNotFound());
        submit(started.replace("\"101\"", "\"102\"")).andExpect(status().isNotFound());
        authority.reportable = false;
        submit(started).andExpect(status().isNotFound()).andExpect(jsonPath("$.errorCode").value("RESOURCE_UNAVAILABLE"));
        authority.reportable = true;
        data(mvc.perform(session(patch(sourcePath())).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"enabled\":false}")).andExpect(status().isOk()));
        submit(started).andExpect(status().isForbidden());
        enable();
        revoke().andExpect(status().isOk());
        submit(started).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.data").doesNotExist());
        assertThat(ledgerCount()).isEqualTo(1);
    }

    @Test
    void sourceManagementRequiresExplicitDelegateAndReturnsOnlySafeCredentialState() throws Exception {
        var admin = new PlatformPrincipal("other", "Other", null, null, "local", Set.of("SUPER_ADMIN"));
        var legacy = new PlatformPrincipal(operator, operator, null, null, "api_token", Set.of("SUPER_ADMIN"), Set.of("skill:manage"));
        mvc.perform(get(sourcePath()).with(authentication(auth(admin)))).andExpect(status().isNotFound());
        mvc.perform(get(SOURCES).with(authentication(auth(admin)))).andExpect(status().isForbidden());
        mvc.perform(session(get(SOURCES))).andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(1));
        mvc.perform(get(sourcePath()).with(authentication(auth(legacy)))).andExpect(status().isForbidden());
        mvc.perform(session(patch(sourcePath())).contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":true}"))
                .andExpect(status().isForbidden());
        JsonNode detail = data(mvc.perform(session(get(sourcePath()))).andExpect(status().isOk()));
        assertThat(detail.toString()).doesNotContain(token, SourceToken.hash(token));
        assertThat(detail.at("/credential/credentialId").asText()).isEqualTo(credentialId);
        assertThat(jdbc.queryForList("SELECT action FROM audit_log WHERE target_id = ?", String.class, sourceKey))
                .contains("GOVERNANCE_SOURCE_REGISTERED", "GOVERNANCE_SOURCE_CREDENTIAL_ROTATED");
    }

    @Test
    void appliesEvidenceAndPausePolicyAndVerifiesEachDigest() throws Exception {
        enable();
        jdbc.update("""
                UPDATE governance_ingest_source SET max_evidence = 'ADAPTER_REPORTED', supports_pause = false
                WHERE id = ?
                """, sourceKey);
        String started = event("evt", "run", 1, "started", "");
        submit(started).andExpect(status().isForbidden());
        submit(event("evt-pause", "run", 2, "paused", "").replace("runtime_observed", "adapter_reported"))
                .andExpect(status().isForbidden());
        String reported = started.replace("runtime_observed", "adapter_reported");
        JsonNode receipt = data(submit(reported).andExpect(status().isOk()));
        String wrongFingerprint = event("evt-bad-fingerprint", "run", 2, "succeeded",
                ",\"packageFingerprint\":\"sha256:" + "b".repeat(64) + "\"")
                .replace("runtime_observed", "adapter_reported");
        submit(wrongFingerprint).andExpect(status().isNotFound());
        String substitutedDigest = wrongFingerprint.replace("packageFingerprint", "complianceSnapshotDigest")
                .replace("b".repeat(64), "a".repeat(64));
        submit(substitutedDigest).andExpect(status().isNotFound());
        assertThat(state("run")).isEqualTo("UNKNOWN");
        assertThat(ledgerCount()).isEqualTo(1);

        JsonNode replacement = data(mvc.perform(session(post(sourcePath() + "/credentials")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"expiresAt\":\"2026-12-02T10:00:00Z\"}"))
                .andExpect(status().isOk()));
        submit(reported).andExpect(status().isUnauthorized());
        token = replacement.path("token").asText();
        assertThat(data(submit(reported).andExpect(status().isOk()))).isEqualTo(receipt);
    }

    @Test
    void boundsBodiesRateAndRejectsSecretsBeforeWritingAnythingExceptQuality() throws Exception {
        enable();
        String valid = event("one", "run", 1, "started", "");
        submit(valid.replace("\"schemaVersion\":1", "\"schemaVersion\":2"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("UNSUPPORTED_SCHEMA"));
        submit(event("one", "run", 1, "started", ",\"actor\":\"operator\"")).andExpect(status().isBadRequest());
        submit(event("one", "run", 1, "started", ",\"traceRef\":\"ghp_" + "A".repeat(20) + "\""))
                .andExpect(status().isBadRequest());
        submit(event("one", "run", 1, "started", ",\"traceRef\":null")).andExpect(status().isBadRequest());
        submit(event("one", "run", 1, "started", ",\"eventId\":\"second\"")).andExpect(status().isBadRequest());
        submit(valid + " ".repeat(1024)).andExpect(status().isPayloadTooLarge());
        mvc.perform(post(EVENTS).header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                .header("Transfer-Encoding", "chunked").content(valid + " ".repeat(1024)))
                .andExpect(status().isPayloadTooLarge());
        assertThat(ledgerCount()).isZero();
        jdbc.update("""
                UPDATE governance_ingest_rate SET used = 16, window_start = date_trunc('minute', statement_timestamp())
                WHERE source_id = ?
                """, sourceKey);
        submit(valid).andExpect(status().isTooManyRequests()).andExpect(header().string("Retry-After", "60"));
        assertThat(ledgerCount()).isZero();
        assertThat(health().at("/rejectedByReason/INVALID_INPUT").asInt()).isEqualTo(4);
        assertThat(health().at("/rejectedByReason/PAYLOAD_TOO_LARGE").asInt()).isEqualTo(2);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void receiptTransactionRechecksRevocationAndDisableAfterWaitingForSourceLock(boolean revoke) throws Exception {
        enable();
        var candidate = receiver.identify(SourceToken.hash(token));
        CountDownLatch revokedWithoutCommit = new CountDownLatch(1);
        CountDownLatch finishRevoke = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var revocation = pool.submit(() -> new TransactionTemplate(transactions).executeWithoutResult(status -> {
                repository.source(sourceKey, true).orElseThrow();
                if (revoke) {
                    repository.revokeCredential(sourceKey, credentialId, NOW).orElseThrow();
                } else {
                    repository.setEnabled(sourceKey, false);
                }
                revokedWithoutCommit.countDown();
                awaitLatch(finishRevoke);
            }));
            try {
                awaitLatch(revokedWithoutCommit);
                assertThat(receiver.identify(SourceToken.hash(token))).isEqualTo(candidate);
                var receipt = pool.submit(() -> submit(event("late", "late", 1, "started", ""))
                        .andExpect(status().is(revoke ? 401 : 403))
                        .andExpect(jsonPath("$.errorCode").value(revoke ? "UNAUTHENTICATED" : "SOURCE_DISABLED")));
                await().atMost(Duration.ofSeconds(5)).until(() -> jdbc.queryForObject("""
                        SELECT count(*) FROM pg_stat_activity
                        WHERE wait_event_type = 'Lock' AND query LIKE '%FOR NO KEY UPDATE OF s%'
                        """, Long.class) > 0);
                finishRevoke.countDown();
                receipt.get(10, TimeUnit.SECONDS);
            } finally {
                finishRevoke.countDown();
            }
            revocation.get(10, TimeUnit.SECONDS);
        }
        assertThat(ledgerCount()).isZero();
        assertThat(projectedCount()).isZero();
    }

    @Test
    void projectionFailureRollsBackLedgerAndAllowsRetry() throws Exception {
        enable();
        jdbc.execute("""
                ALTER TABLE governance_run_projection ADD CONSTRAINT t04_projection_failure
                CHECK (run_id <> 'projection-failure') NOT VALID
                """);
        String event = event("evt", "projection-failure", 1, "started", "");
        try {
            submit(event).andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.errorCode").value("TEMPORARY_UNAVAILABLE"));
            assertThat(ledgerCount()).isZero();
        } finally {
            jdbc.execute("ALTER TABLE governance_run_projection DROP CONSTRAINT t04_projection_failure");
        }
        submit(event).andExpect(status().isOk());
        assertThat(ledgerCount()).isEqualTo(1);
    }

    private void enable() throws Exception {
        mvc.perform(session(patch(sourcePath())).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":true}"))
                .andExpect(status().isOk());
    }

    private ResultActions revoke() throws Exception {
        return mvc.perform(session(post(sourcePath() + "/credentials/" + credentialId + "/revoke")).with(csrf()));
    }

    private JsonNode health() throws Exception {
        return data(mvc.perform(session(get(sourcePath()))).andExpect(status().isOk())).path("health");
    }

    private ResultActions submit(String event) throws Exception {
        return mvc.perform(post(EVENTS).header("Authorization", "Bearer " + token)
                .header("X-Request-Id", "receipt-fixture")
                .contentType(MediaType.APPLICATION_JSON).content(event));
    }

    private String event(String evt, String run, int seq, String type, String extra) {
        return """
                {"schemaVersion":1,"eventId":"%s","runId":"%s","sequence":%d,"eventType":"%s",
                 "occurredAt":"2026-11-30T02:10:0%dZ","adapterVersion":"1.0.0",
                 "versionRef":{"assetRef":{"registryId":"fixture","assetType":"skill","stableId":"101"},
                 "immutableVersionId":"201"},"namespace":"%s","resolvedVersion":"1.0.0","evidence":"runtime_observed"%s}
                """.formatted(evt, run, seq, type, seq, namespace, extra);
    }

    private JsonNode data(ResultActions result) throws Exception {
        return mapper.readTree(result.andReturn().getResponse().getContentAsByteArray()).path("data");
    }

    private MockHttpServletRequestBuilder session(MockHttpServletRequestBuilder request) {
        return request.with(authentication(auth(new PlatformPrincipal(operator, operator, null, null, "local", Set.of()))));
    }

    private static UsernamePasswordAuthenticationToken auth(PlatformPrincipal principal) {
        return UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of());
    }

    private String sourcePath() {
        return SOURCES + "/" + sourceId;
    }

    private String state(String runId) {
        return jdbc.queryForObject("SELECT state FROM governance_run_reconciled(?) WHERE run_id = ?", String.class, sourceKey, runId);
    }

    private long ledgerCount() {
        return jdbc.queryForObject("SELECT count(*) FROM governance_run_event WHERE source_id = ?", Long.class, sourceKey);
    }

    private long projectedCount() {
        return jdbc.queryForObject("SELECT count(*) FROM governance_run_projection WHERE source_id = ?", Long.class, sourceKey);
    }

    private static void awaitLatch(CountDownLatch latch) {
        try {
            assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new AssertionError(error);
        }
    }

    static class FixtureVersionAuthority implements GovernanceIngestVersionAuthority {
        volatile boolean reportable = true;

        @Override
        public Optional<VerifiedVersion> verify(GovernanceSource source, VersionRef versionRef, String resolvedVersion) {
            var exact = new VersionRef(new AssetRef(
                    "fixture", AssetType.SKILL, "101"), "201");
            return reportable && exact.equals(versionRef) ? Optional.of(new VerifiedVersion(exact, source.namespace(),
                    "1.0.0", "sha256:" + "a".repeat(64), null, null)) : Optional.empty();
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableWebMvc
    @EnableWebSecurity
    @EnableTransactionManagement
    @Import({GovernanceIngestConfig.class, GovernanceIngestSecurity.class, GovernanceRunEventsController.class,
            GovernanceSourcesController.class, GovernanceJson.class, GovernanceHttpErrors.class,
            GovernanceReceiver.class, GovernanceSources.class, GovernanceIngestHealthQueryRepository.class,
            JdbcGovernanceIngestRepository.class, ApiResponseFactory.class, AuditLogService.class, RequestIdAccessor.class})
    static class TestConfig {
        @Bean
        DataSource dataSource() {
            String schema = "t04_" + UUID.randomUUID().toString().replace("-", "");
            var dataSource = new DriverManagerDataSource(POSTGRES.getJdbcUrl(),
                    POSTGRES.getUsername(), POSTGRES.getPassword());
            dataSource.setSchema(schema);
            Flyway.configure().dataSource(dataSource).schemas(schema).locations("classpath:db/migration").load().migrate();
            return dataSource;
        }

        @Bean JdbcTemplate jdbcTemplate(DataSource source) { return new JdbcTemplate(source); }

        @Bean
        PlatformTransactionManager transactionManager(DataSource source) { return new JdbcTransactionManager(source); }

        @Bean Clock clock() { return Clock.fixed(NOW, ZoneOffset.UTC); }

        @Bean
        ObjectMapper objectMapper() { return Jackson2ObjectMapperBuilder.json().build(); }

        @Bean FixtureVersionAuthority versionAuthority() { return new FixtureVersionAuthority(); }

        @Bean
        AuditLogRepository auditLogRepository(JdbcTemplate jdbc) {
            return new AuditLogRepository() {
                @Override
                public AuditLog save(AuditLog log) {
                    jdbc.update("""
                            INSERT INTO audit_log (actor_user_id, action, target_type, target_id, request_id, detail_json, created_at)
                            VALUES (?, ?, ?, ?, ?, ?::jsonb, ?)
                            """, log.getActorUserId(), log.getAction(), log.getTargetType(), log.getTargetId(),
                            log.getRequestId(), log.getDetailJson(), Timestamp.from(log.getCreatedAt()));
                    return log;
                }

                @Override
                public Page<AuditLog> search(String actorUserId, String action, Pageable pageable) {
                    throw new UnsupportedOperationException();
                }
            };
        }

        @Bean
        @Order(10)
        SecurityFilterChain fallback(HttpSecurity http) throws Exception {
            return http.authorizeHttpRequests(auth -> auth.anyRequest().authenticated()).build();
        }
    }
}
