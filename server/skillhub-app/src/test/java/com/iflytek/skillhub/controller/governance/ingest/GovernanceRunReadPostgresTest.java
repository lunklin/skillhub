package com.iflytek.skillhub.controller.governance.ingest;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.iflytek.skillhub.auth.rbac.PlatformPrincipal;
import com.iflytek.skillhub.domain.audit.AuditLog;
import com.iflytek.skillhub.domain.audit.AuditLogRepository;
import com.iflytek.skillhub.domain.audit.AuditLogService;
import com.iflytek.skillhub.domain.governance.ingest.GovernanceIngestRepository;
import com.iflytek.skillhub.domain.governance.ingest.GovernanceIngestRepository.AcceptedEvent;
import com.iflytek.skillhub.domain.governance.ingest.GovernanceIngestRepository.Actor;
import com.iflytek.skillhub.domain.governance.ingest.GovernanceIngestRepository.Receipt;
import com.iflytek.skillhub.domain.governance.ingest.GovernanceSource.Classification;
import com.iflytek.skillhub.domain.governance.ingest.RunEvent;
import com.iflytek.skillhub.domain.governance.ingest.RunEvent.*;
import com.iflytek.skillhub.domain.governance.ingest.RunProjection;
import com.iflytek.skillhub.domain.user.UserAccount;
import com.iflytek.skillhub.domain.user.UserAccountRepository;
import com.iflytek.skillhub.dto.ApiResponseFactory;
import com.iflytek.skillhub.filter.RequestIdFilter;
import com.iflytek.skillhub.governance.catalog.CatalogQueryRepository;
import com.iflytek.skillhub.governance.catalog.RunTargetVersionReader;
import com.iflytek.skillhub.infra.governance.feedback.JdbcRunFeedbackRepository;
import com.iflytek.skillhub.infra.jpa.JdbcGovernanceIngestRepository;
import com.iflytek.skillhub.observability.RequestIdAccessor;
import com.iflytek.skillhub.repository.GovernanceIngestHealthQueryRepository;
import com.iflytek.skillhub.service.governance.ingest.GovernanceIngestConfig;
import com.iflytek.skillhub.service.governance.ingest.GovernanceSources;
import com.iflytek.skillhub.service.governance.runs.GovernanceFeedback;
import com.iflytek.skillhub.service.governance.runs.GovernanceRunAccess;
import com.iflytek.skillhub.service.governance.runs.GovernanceRuns;
import com.iflytek.skillhub.service.governance.runs.RunReadQueryRepository;
import com.iflytek.skillhub.support.PostgresTestImage;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.sql.DataSource;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static com.iflytek.skillhub.domain.governance.ingest.RunEvent.Evidence.RUNTIME_OBSERVED;
import static com.iflytek.skillhub.domain.governance.ingest.RunEvent.Evidence.SELF_REPORTED;
import static com.iflytek.skillhub.domain.governance.ingest.RunEvent.Type.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringJUnitWebConfig(GovernanceRunReadPostgresTest.Config.class)
@TestPropertySource(properties = {
        "skillhub.governance.registry-id=fixture",
        "skillhub.governance.catalog.enabled=true",
        "skillhub.governance.run-read.enabled=true",
        "skillhub.governance.ingest.enabled=true"
})
@Testcontainers
class GovernanceRunReadPostgresTest {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(PostgresTestImage.name())
            .withNetwork(Network.newNetwork());

    private static final String RUNS = "/api/v1/governance/runs";
    private static final String FEEDBACK = "/api/v1/governance/feedback";
    private static final Instant NOW = Instant.parse("2026-12-01T00:00:00Z");
    private static final Instant BEGIN = Instant.parse("2026-11-20T00:00:00Z");
    private static final String SUMMARY = "Synthetic fixture needs clearer instructions.";

    @Autowired WebApplicationContext context;
    @Autowired RequestIdAccessor requestIds;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;
    @Autowired GovernanceIngestRepository intake;

    MockMvc mvc;
    String namespace;
    String employee;
    String maintainer;
    String manager;
    String outsider;
    String source;
    long namespaceId;
    long sourceKey;

    @BeforeEach
    void fixture() {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(new RequestIdFilter(requestIds))
                .apply(springSecurity()).build();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        employee = user("employee-" + suffix);
        maintainer = user("maintainer-" + suffix);
        manager = user("manager-" + suffix);
        outsider = user("outsider-" + suffix);
        namespace = "space-" + suffix;
        namespaceId = jdbc.queryForObject("""
                INSERT INTO namespace (slug, display_name, type, created_by)
                VALUES (?, 'Synthetic namespace', 'TEAM', ?) RETURNING id
                """, Long.class, namespace, maintainer);
        jdbc.update("INSERT INTO namespace_member (namespace_id, user_id, role) VALUES (?, ?, 'OWNER')",
                namespaceId, maintainer);
        grant(employee, "OWN");
        grant(maintainer, "DETAIL");
        grant(manager, "AGGREGATE");
        source = "source-" + suffix;
        sourceKey = jdbc.queryForObject("""
                INSERT INTO governance_ingest_source (source_id, registry_id, namespace_id, registered_namespace,
                    enabled, classification, max_evidence, supports_pause, allowed_versions)
                VALUES (?, 'fixture', ?, ?, TRUE, 'L1', 'RUNTIME_OBSERVED', TRUE, '[]') RETURNING id
                """, Long.class, source, namespaceId, namespace);
    }

    @Test
    void fixedVersionsAndVisibleRelationshipsApplyBeforeCountsAndPagination() throws Exception {
        VersionRef root = skill("PRIVATE");
        VersionRef child = skill("PUBLIC");
        run("private-root", root, employee, "person", null, null, BEGIN, RUNTIME_OBSERVED, STARTED, SUCCEEDED);
        run("child-a", child, employee, "person", "private-root", "private-root", BEGIN.plusSeconds(1),
                RUNTIME_OBSERVED, STARTED, SUCCEEDED);
        run("child-b", child, employee, "person", "private-root", "child-a", BEGIN.plusSeconds(2),
                RUNTIME_OBSERVED, STARTED, FAILED);
        run("same-id-service", child, employee, "service", null, null, BEGIN.plusSeconds(3),
                RUNTIME_OBSERVED, STARTED, SUCCEEDED);
        run("exclusive-end", child, employee, "person", null, null, BEGIN.plusSeconds(10),
                RUNTIME_OBSERVED, STARTED, SUCCEEDED);
        run("before-start", child, employee, "person", null, null, BEGIN.minusSeconds(1),
                RUNTIME_OBSERVED, STARTED, SUCCEEDED);
        VersionRef newer = publishVersion(Long.parseLong(child.assetRef().stableId()), "v2");
        assertThat(newer).isNotEqualTo(child);

        var employeePage = interval(RUNS, employee).param("size", "1");
        mvc.perform(employeePage).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.items[0].runRef.runId").value("child-b"))
                .andExpect(jsonPath("$.data.items[0].root").isEmpty())
                .andExpect(jsonPath("$.data.items[0].parent").isEmpty());
        mvc.perform(interval(RUNS, employee).param("page", "1").param("size", "1"))
                .andExpect(jsonPath("$.data.items[0].runRef.runId").value("child-a"));
        mvc.perform(interval(RUNS, maintainer).param("size", "2"))
                .andExpect(jsonPath("$.data.items[1].runRef.runId").value("child-b"))
                .andExpect(jsonPath("$.data.items[1].root.runId").value("private-root"))
                .andExpect(jsonPath("$.data.items[1].parent.runId").value("child-a"));
        String runPath = RUNS + "/" + source + "/child-b";
        mvc.perform(get(runPath).with(identity(maintainer))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.run.root.runId").value("private-root"))
                .andExpect(jsonPath("$.data.run.parent.runId").value("child-a"))
                .andExpect(jsonPath("$.data.run.versionRef.immutableVersionId").value(child.immutableVersionId()))
                .andExpect(jsonPath("$.data.run.resolvedVersion").value("v1"))
                .andExpect(jsonPath("$.data.run.startedAt").value("2026-11-20T00:00:02Z"))
                .andExpect(jsonPath("$.data.timeline[1].errorCategory").value("runtime"))
                .andExpect(jsonPath("$.data.timeline[1].traceRef").doesNotExist())
                .andExpect(jsonPath("$.data.timeline[1].eventId").doesNotExist());
        assertThat(getData(get(runPath).with(identity(employee))).path("run").path("root").isNull()).isTrue();

        mvc.perform(interval(RUNS + "/summary", maintainer).param("actorId", employee))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.workCount").value(2))
                .andExpect(jsonPath("$.data.assetRunCount").value(4))
                .andExpect(jsonPath("$.data.activeActors.people").value(1))
                .andExpect(jsonPath("$.data.activeActors.services").value(1));
        mvc.perform(interval(RUNS + "/summary", employee).param("assetType", "skill")
                        .param("stableId", child.assetRef().stableId()).param("immutableVersionId", child.immutableVersionId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.workCount").value(0))
                .andExpect(jsonPath("$.data.assetRunCount").value(2))
                .andExpect(jsonPath("$.data.byVersion[0].versionRef.immutableVersionId").value(child.immutableVersionId()));

        for (String id : List.of("private-root", "not-found", "same-id-service")) {
            mvc.perform(get(RUNS + "/" + source + "/" + id).with(identity(employee)))
                    .andExpect(status().isNotFound()).andExpect(jsonPath("$.errorCode").value("RESOURCE_UNAVAILABLE"));
        }
        mvc.perform(get(runPath).with(identity(outsider))).andExpect(status().isNotFound());
        mvc.perform(get(runPath).with(token(maintainer, "read"))).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("FORBIDDEN"));
        mvc.perform(get(runPath).with(token(maintainer, "governance:run:read"))).andExpect(status().isOk());
        mvc.perform(get(runPath).with(authentication(UsernamePasswordAuthenticationToken.authenticated(
                        new GovernanceIngestSecurity.SourceIdentity(null, null), null, List.of()))))
                .andExpect(status().isUnauthorized());
        mvc.perform(get(RUNS).with(identity(outsider))).andExpect(jsonPath("$.data.total").value(0));
        mvc.perform(get(RUNS + "/summary").with(identity(employee)).param("page", "0")).andExpect(status().isBadRequest());
        mvc.perform(get(RUNS).with(identity(employee)).param("from", "2026-11-20T00:00:00Z")).andExpect(status().isBadRequest());
        mvc.perform(get(RUNS).with(identity(employee)).param("immutableVersionId", "123")).andExpect(status().isBadRequest());
    }

    @Test
    void usesTrustedDenominatorAndKeepsQualityBucketsAndCoverageSeparate() throws Exception {
        VersionRef asset = skill("PUBLIC");
        run("success", asset, employee, "person", null, null, BEGIN, RUNTIME_OBSERVED, STARTED, SUCCEEDED);
        run("failure", asset, employee, "service", null, null, BEGIN, RUNTIME_OBSERVED, STARTED, FAILED);
        run("cancel", asset, employee, "person", null, null, BEGIN, RUNTIME_OBSERVED, STARTED, CANCELLED);
        run("conflict", asset, "no-active-identity", "person", null, null, BEGIN, RUNTIME_OBSERVED, STARTED, SUCCEEDED, FAILED);
        run("paused", asset, employee, "person", null, null, NOW.minusSeconds(600), RUNTIME_OBSERVED, STARTED, PAUSED);
        run("incomplete", asset, employee, "person", null, null, BEGIN, RUNTIME_OBSERVED, STARTED);
        run("low", asset, employee, "person", null, null, BEGIN, SELF_REPORTED, STARTED, SUCCEEDED);
        run("pending", asset, employee, "person", "unknown-root", "unknown-root", BEGIN, RUNTIME_OBSERVED, STARTED, FAILED);

        JsonNode summary = getData(get(RUNS + "/summary").with(identity(maintainer)));
        assertThat(summary.path("runCount").asInt()).isEqualTo(8);
        assertThat(summary.path("workCount").asInt()).isEqualTo(6);
        assertThat(summary.path("assetRunCount").asInt()).isEqualTo(6);
        assertThat(summary.path("successDenominator").asInt()).isEqualTo(2);
        assertThat(summary.path("successRate").asDouble()).isEqualTo(0.5);
        for (String bucket : List.of("succeeded", "failed", "cancelled", "conflict", "paused",
                "incomplete", "unknown", "pending_reconciliation")) {
            assertThat(summary.path("byState").path(bucket).asInt()).as(bucket).isEqualTo(1);
        }
        assertThat(summary.path("activeActors").path("unknownRuns").asInt()).isEqualTo(1);
        assertThat(summary.path("coverage").path("coverageRate").isNull()).isTrue();
        assertThat(summary.path("coverage").path("installs").isNull()).isTrue();
        assertThat(summary.path("coverage").path("downloads").isNull()).isTrue();

        var cancelled = getData(get(RUNS + "/summary").with(identity(maintainer)).param("state", "cancelled"));
        assertThat(cancelled.path("successDenominator").asInt()).isZero();
        assertThat(cancelled.path("successRate").isNull()).isTrue();
        var empty = get(RUNS + "/summary").with(identity(maintainer)).param("state", "running");
        mvc.perform(empty).andExpect(jsonPath("$.data.coverage.sourceStatus").value("not_connected"));
        jdbc.update("UPDATE governance_ingest_source SET allowed_versions = ?::jsonb WHERE id = ?",
                mapper.writeValueAsString(List.of(asset)), sourceKey);
        mvc.perform(empty).andExpect(jsonPath("$.data.coverage.sourceStatus").value("not_connected"));
        mvc.perform(get(RUNS + "/summary").with(identity(outsider)))
                .andExpect(jsonPath("$.data.coverage.sourceStatus").value("unknown"));
        jdbc.update("UPDATE governance_ingest_source SET enabled = FALSE WHERE id = ?", sourceKey);
        mvc.perform(get(RUNS + "/" + source + "/success").with(identity(maintainer))).andExpect(status().isOk());
    }

    @Test
    void enabledSourceWithoutLiveCredentialRemainsUnconnected() throws Exception {
        VersionRef asset = skill("PUBLIC");
        jdbc.update("UPDATE governance_ingest_source SET allowed_versions = ?::jsonb WHERE id = ?",
                mapper.writeValueAsString(List.of(asset)), sourceKey);
        jdbc.update("""
                INSERT INTO governance_source_operator VALUES ('fixture', ?, ?, TRUE, 'RUNTIME_OBSERVED', TRUE)
                """, namespaceId, maintainer);
        jdbc.update("INSERT INTO governance_source_assignment VALUES (?, ?)", sourceKey, maintainer);
        var detail = get("/api/v1/governance/sources/" + source).with(identity(maintainer));
        var summary = get(RUNS + "/summary").with(identity(maintainer));
        mvc.perform(detail).andExpect(jsonPath("$.data.connectionState").value("NOT_CONNECTED"));
        mvc.perform(summary).andExpect(jsonPath("$.data.coverage.sourceStatus").value("not_connected"));

        var id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO governance_ingest_credential (credential_id, source_id, token_hash, expires_at)
                VALUES (?, ?, ?, ?)
                """, id, sourceKey, id.toString().replace("-", "").repeat(2), Timestamp.from(NOW.plusSeconds(60)));
        mvc.perform(detail).andExpect(jsonPath("$.data.connectionState").value("AWAITING_EVENTS"));
        mvc.perform(summary).andExpect(jsonPath("$.data.coverage.sourceStatus").value("no_visible_returns"));

        jdbc.update("UPDATE governance_ingest_credential SET expires_at = ? WHERE credential_id = ?", Timestamp.from(NOW), id);
        mvc.perform(detail).andExpect(jsonPath("$.data.connectionState").value("NOT_CONNECTED"));
        mvc.perform(summary).andExpect(jsonPath("$.data.coverage.sourceStatus").value("not_connected"));
        jdbc.update("UPDATE governance_ingest_credential SET expires_at = ?, revoked_at = ? WHERE credential_id = ?",
                Timestamp.from(NOW.plusSeconds(60)), Timestamp.from(NOW), id);
        mvc.perform(detail).andExpect(jsonPath("$.data.connectionState").value("NOT_CONNECTED"));
        mvc.perform(summary).andExpect(jsonPath("$.data.coverage.sourceStatus").value("not_connected"));
    }

    @Test
    void historicalRunSurvivesHardDeletedSkillOnlyWithinCurrentNamespaceManagement() throws Exception {
        VersionRef asset = skill("PUBLIC");
        run("historical", asset, employee, "person", null, null, BEGIN, RUNTIME_OBSERVED, STARTED, SUCCEEDED);
        String path = RUNS + "/" + source + "/historical";
        mvc.perform(get(path).with(identity(employee))).andExpect(status().isOk());

        long skillId = Long.parseLong(asset.assetRef().stableId());
        jdbc.update("UPDATE skill SET latest_version_id = NULL WHERE id = ?", skillId);
        jdbc.update("DELETE FROM skill_version WHERE skill_id = ?", skillId);
        jdbc.update("DELETE FROM skill WHERE id = ?", skillId);
        mvc.perform(get(path).with(identity(maintainer))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.run.versionRef.immutableVersionId").value(asset.immutableVersionId()))
                .andExpect(jsonPath("$.data.run.resolvedVersion").value("v1"));
        mvc.perform(get(path).with(identity(employee))).andExpect(status().isNotFound());
        jdbc.update("DELETE FROM namespace_member WHERE namespace_id = ? AND user_id = ?", namespaceId, maintainer);
        mvc.perform(get(path).with(identity(maintainer))).andExpect(status().isNotFound());
    }

    @Test
    void aggregateOnlyBlocksDetailAndNarrowFiltersAndSuppressesSmallCells() throws Exception {
        VersionRef asset = skill("PUBLIC");
        run("one", asset, employee, "person", null, null, BEGIN, RUNTIME_OBSERVED, STARTED, SUCCEEDED);
        var request = get(RUNS + "/summary").with(identity(manager));
        var suppressed = getData(request);
        assertThat(suppressed.path("disclosure").asText()).isEqualTo("suppressed");
        assertThat(suppressed.path("runCount").isNull()).isTrue();
        assertThat(suppressed.path("activeActors").isNull()).isTrue();
        mvc.perform(get(RUNS).with(identity(manager))).andExpect(status().isForbidden());
        mvc.perform(get(RUNS + "/" + source + "/one").with(identity(manager))).andExpect(status().isNotFound());
        for (String filter : List.of("actorId", "sourceId", "state", "assetType")) {
            String value = switch (filter) {
                case "actorId" -> employee;
                case "sourceId" -> source;
                case "state" -> "succeeded";
                default -> "skill";
            };
            mvc.perform(get(RUNS + "/summary").with(identity(manager)).param(filter, value))
                    .andExpect(status().isForbidden());
        }
        mvc.perform(interval(RUNS + "/summary", manager)).andExpect(status().isForbidden());
        for (int index = 0; index < 4; index++) {
            run("cohort-" + index, asset, user("person-" + namespace + "-" + index), "person",
                    null, null, BEGIN, RUNTIME_OBSERVED, STARTED, SUCCEEDED);
        }
        var released = getData(request);
        assertThat(released.path("disclosure").asText()).isEqualTo("aggregate");
        assertThat(released.path("successDenominator").asInt()).isEqualTo(5);
        assertThat(released.path("byVersion").isEmpty()).isTrue();
        assertThat(released.path("bySource").isEmpty()).isTrue();
        assertThat(released.path("activeActors").isNull()).isTrue();

        long detailNamespace = jdbc.queryForObject("""
                INSERT INTO namespace (slug, display_name, type) VALUES (?, 'Another scope', 'TEAM') RETURNING id
                """, Long.class, namespace + "-detail");
        jdbc.update("INSERT INTO governance_run_read_grant VALUES ('fixture', ?, ?, 'DETAIL')", detailNamespace, manager);
        assertThat(getData(get(RUNS + "/summary").with(identity(manager))).path("runCount").asInt()).isZero();
        var monthly = getData(get(RUNS + "/summary").with(identity(manager)).param("aggregate", "true"));
        assertThat(monthly.path("runCount").asInt()).isEqualTo(5);
        assertThat(monthly.path("bySource").isEmpty()).isTrue();
        mvc.perform(get(RUNS + "/summary").with(identity(manager)).param("aggregate", "true").param("sourceId", source))
                .andExpect(status().isForbidden());
    }

    @Test
    void l2TargetsOldVersionOrRunRechecksAclAndAuditsOnlySuccessfulChanges() throws Exception {
        VersionRef old = skill("NAMESPACE_ONLY");
        jdbc.update("INSERT INTO namespace_member (namespace_id, user_id, role) VALUES (?, ?, 'MEMBER')", namespaceId, employee);
        run("feedback-run", old, employee, "person", null, null, BEGIN, RUNTIME_OBSERVED, STARTED, SUCCEEDED);
        VersionRef current = publishVersion(Long.parseLong(old.assetRef().stableId()), "v2");
        jdbc.update("""
                INSERT INTO governance_feedback_grant (registry_id, namespace_id, user_id, can_submit, can_handle)
                VALUES ('fixture', ?, ?, TRUE, FALSE), ('fixture', ?, ?, FALSE, TRUE)
                """, namespaceId, employee, namespaceId, maintainer);
        String versionTarget = "{\"versionRef\":" + mapper.writeValueAsString(old) + "}";
        String runTarget = "{\"runRef\":{\"sourceId\":\"" + source + "\",\"runId\":\"feedback-run\"}}";
        mvc.perform(postFeedback(employee, versionTarget, SUMMARY)).andExpect(status().isForbidden());
        jdbc.update("INSERT INTO governance_feedback_policy VALUES ('fixture', ?, 'L2', ?)", namespaceId, maintainer);
        jdbc.update("INSERT INTO governance_feedback_summary_policy VALUES ('fixture', ?, 'issue', ?)", namespaceId, SUMMARY);
        mvc.perform(get(FEEDBACK + "/options").with(identity(employee))
                        .param("sourceId", source).param("runId", "feedback-run"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data[0].summary").value(SUMMARY));
        mvc.perform(get(FEEDBACK + "/options").with(identity(maintainer))
                        .param("sourceId", source).param("runId", "feedback-run"))
                .andExpect(status().isForbidden());
        mvc.perform(get(FEEDBACK + "/options").with(token(employee, "manage"))
                        .param("sourceId", source).param("runId", "feedback-run"))
                .andExpect(status().isForbidden());
        mvc.perform(get(FEEDBACK + "/options").with(identity(employee))
                        .param("sourceId", source).param("runId", "feedback-run").param("assetType", "skill"))
                .andExpect(status().isBadRequest());
        mvc.perform(postFeedback(employee, versionTarget, "Unreviewed synthetic credential text"))
                .andExpect(status().isBadRequest());
        mvc.perform(postFeedback(outsider, versionTarget, SUMMARY)).andExpect(status().isNotFound());
        mvc.perform(postFeedback(employee, versionTarget.replace("fixture", "other-registry"), SUMMARY))
                .andExpect(status().isNotFound());
        mvc.perform(postFeedback(employee, versionTarget.substring(0, versionTarget.length() - 1) + ","
                        + runTarget.substring(1), SUMMARY)).andExpect(status().isBadRequest());
        mvc.perform(postFeedback(employee, versionTarget, SUMMARY).with(token(employee, "manage")))
                .andExpect(status().isForbidden());

        var versionFeedback = getData(postFeedback(employee, versionTarget, SUMMARY).header("X-Request-Id", "l2-example"));
        var runFeedback = getData(postFeedback(employee, runTarget, SUMMARY));
        String id = versionFeedback.path("feedbackId").asText();
        assertThat(versionFeedback.path("assigneeId").asText()).isEqualTo(maintainer);
        assertThat(versionFeedback.path("status").asText()).isEqualTo("open");
        assertThat(runFeedback.path("versionRef").path("immutableVersionId").asText()).isEqualTo(old.immutableVersionId());
        mvc.perform(get(RUNS + "/" + source + "/feedback-run").with(identity(maintainer)))
                .andExpect(jsonPath("$.data.feedback.total").value(1));
        mvc.perform(get(RUNS + "/" + source + "/feedback-run").with(identity(maintainer)).param("feedbackPage", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.feedback.total").value(1))
                .andExpect(jsonPath("$.data.feedback.items").isEmpty());
        String versionPath = FEEDBACK + "/versions/skill/" + old.assetRef().stableId() + "/";
        mvc.perform(get(versionPath + current.immutableVersionId()).with(identity(employee)))
                .andExpect(jsonPath("$.data.total").value(0));

        mvc.perform(statusChange(employee, id, 1)).andExpect(status().isForbidden());
        mvc.perform(statusChange(outsider, id, 1)).andExpect(status().isNotFound());
        var start = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var first = workers.submit(() -> updateStatus(start, id));
            var second = workers.submit(() -> updateStatus(start, id));
            start.countDown();
            assertThat(List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(200, 409);
        }
        mvc.perform(statusChange(maintainer, id, 1)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("CONFLICT"));
        mvc.perform(get(versionPath + old.immutableVersionId()).with(identity(employee)))
                .andExpect(jsonPath("$.data.items[0].status").value("in_progress"))
                .andExpect(jsonPath("$.data.items[0].revision").value(2));
        assertThat(jdbc.queryForList("""
                SELECT detail_json::text FROM audit_log WHERE target_type = 'GOVERNANCE_FEEDBACK' AND target_id = ?
                """, String.class, Long.parseLong(id))).hasSize(2).allMatch(audit -> !audit.contains(SUMMARY));
        assertThat(jdbc.queryForObject("""
                SELECT request_id FROM audit_log WHERE target_type = 'GOVERNANCE_FEEDBACK' AND target_id = ?
                    AND action = 'GOVERNANCE_FEEDBACK_CREATED'
                """, String.class, Long.parseLong(id))).isEqualTo("l2-example");

        jdbc.update("DELETE FROM namespace_member WHERE namespace_id = ? AND user_id = ?", namespaceId, employee);
        mvc.perform(get(versionPath + old.immutableVersionId()).with(identity(employee))).andExpect(status().isNotFound());
        mvc.perform(get(RUNS + "/" + source + "/feedback-run").with(identity(employee))).andExpect(status().isNotFound());
        jdbc.update("DELETE FROM governance_feedback_policy WHERE registry_id = 'fixture' AND namespace_id = ?", namespaceId);
        mvc.perform(statusChange(maintainer, id, 2)).andExpect(status().isNotFound());
        mvc.perform(get(versionPath + old.immutableVersionId()).with(identity(maintainer)))
                .andExpect(jsonPath("$.data.total").value(0));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM user_account WHERE id = 'pre-v133-fixture'", Long.class))
                .isEqualTo(1L);
    }

    private int updateStatus(CountDownLatch start, String id) throws Exception {
        if (!start.await(15, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Concurrent test did not start");
        }
        return mvc.perform(statusChange(maintainer, id, 1)).andReturn().getResponse().getStatus();
    }

    private MockHttpServletRequestBuilder postFeedback(
            String actor, String target, String text) throws Exception {
        return post(FEEDBACK).with(identity(actor)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"target\":" + target + ",\"category\":\"issue\",\"rating\":4,\"summary\":"
                        + mapper.writeValueAsString(text) + "}");
    }

    private RequestBuilder statusChange(String actor, String id, long revision) {
        return patch(FEEDBACK + "/" + id).with(identity(actor)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"in_progress\",\"expectedRevision\":" + revision + "}");
    }

    private MockHttpServletRequestBuilder interval(String path, String actor) {
        return get(path).with(identity(actor)).param("from", "2026-11-20T08:00:00+08:00")
                .param("to", "2026-11-20T00:00:10Z");
    }

    private JsonNode getData(RequestBuilder builder) throws Exception {
        return mapper.readTree(mvc.perform(builder).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsByteArray()).path("data");
    }

    private void grant(String actor, String access) {
        jdbc.update("INSERT INTO governance_run_read_grant VALUES ('fixture', ?, ?, ?)", namespaceId, actor, access);
    }

    private String user(String id) {
        jdbc.update("INSERT INTO user_account (id, display_name) VALUES (?, 'Synthetic user')", id);
        return id;
    }

    private VersionRef skill(String visibility) {
        long id = jdbc.queryForObject("""
                INSERT INTO skill (namespace_id, slug, display_name, owner_id, created_by, visibility)
                VALUES (?, ?, 'Synthetic skill', ?, ?, ?) RETURNING id
                """, Long.class, namespaceId, UUID.randomUUID().toString(), maintainer, maintainer, visibility);
        return publishVersion(id, "v1");
    }

    private VersionRef publishVersion(long assetId, String label) {
        long id = jdbc.queryForObject("""
                INSERT INTO skill_version (skill_id, version, status, download_ready, created_by)
                VALUES (?, ?, 'PUBLISHED', TRUE, ?) RETURNING id
                """, Long.class, assetId, label, maintainer);
        jdbc.update("UPDATE skill SET latest_version_id = ? WHERE id = ?", id, assetId);
        return new VersionRef(new AssetRef("fixture", AssetType.SKILL, Long.toString(assetId)), Long.toString(id));
    }

    private void run(String id, VersionRef version, String actor, String kind, String root, String parent,
                     Instant when, Evidence evidence, Type... types) {
        for (int index = 0; index < types.length; index++) {
            Type type = types[index];
            long sequence = index + 1;
            String eventId = id + "-" + sequence;
            var event = new RunEvent(1, eventId, id, sequence, type, when.plusSeconds(index), "1",
                    version, namespace, "v1", evidence, root, parent, null, null, null, null, "synthetic-trace",
                    type == FAILED ? ErrorCategory.RUNTIME : null, null);
            var receipt = new Receipt(1, UUID.randomUUID().toString(), source, eventId, id, sequence, when.plusSeconds(index));
            assertThat(intake.append(sourceKey, new AcceptedEvent(receipt, event, "a".repeat(64),
                    new Actor(kind, actor), Classification.L1), null)).isTrue();
        }
        var events = intake.runEvents(sourceKey, id);
        intake.project(sourceKey, events.getFirst(), RunProjection.replay(events));
    }

    private static RequestPostProcessor identity(String user) {
        return identity(new PlatformPrincipal(user, "Synthetic principal", null, null, "local", Set.of("SUPER_ADMIN")));
    }

    private static RequestPostProcessor token(String user, String scope) {
        return identity(new PlatformPrincipal(user, "Synthetic principal", null, null, "api_token",
                Set.of("USER"), Set.of(scope)));
    }

    private static RequestPostProcessor identity(PlatformPrincipal principal) {
        return authentication(UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of()));
    }

    @Configuration(proxyBeanMethods = false)
    @EnableWebMvc
    @EnableWebSecurity
    @EnableTransactionManagement
    @Import({GovernanceRunReadController.class, GovernanceSourcesController.class, GovernanceJson.class,
            GovernanceHttpErrors.class, GovernanceRuns.class, GovernanceSources.class, GovernanceIngestHealthQueryRepository.class,
            GovernanceFeedback.class, GovernanceRunAccess.class, RunReadQueryRepository.class, RunTargetVersionReader.class,
            GovernanceIngestConfig.class, CatalogQueryRepository.class,
            JdbcGovernanceIngestRepository.class, JdbcRunFeedbackRepository.class, AuditLogService.class,
            ApiResponseFactory.class, RequestIdAccessor.class})
    static class Config {
        @Bean
        DataSource dataSource() {
            String schema = "t06_" + UUID.randomUUID().toString().replace("-", "");
            var source = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
            source.setSchema(schema);
            Flyway.configure().dataSource(source).schemas(schema).locations("classpath:db/migration")
                    .target("131").load().migrate();
            new JdbcTemplate(source).update("INSERT INTO user_account (id, display_name) VALUES ('pre-v133-fixture', 'Synthetic')");
            Flyway.configure().dataSource(source).schemas(schema).locations("classpath:db/migration").load().migrate();
            return source;
        }

        @Bean JdbcTemplate jdbc(DataSource source) { return new JdbcTemplate(source); }
        @Bean NamedParameterJdbcTemplate named(JdbcTemplate jdbc) { return new NamedParameterJdbcTemplate(jdbc); }
        @Bean PlatformTransactionManager transactionManager(DataSource source) { return new JdbcTransactionManager(source); }
        @Bean Clock clock() { return Clock.fixed(NOW, ZoneOffset.UTC); }
        @Bean ObjectMapper mapper() { return Jackson2ObjectMapperBuilder.json().build(); }

        @Bean
        UserAccountRepository accounts(JdbcTemplate jdbc) {
            var users = mock(UserAccountRepository.class);
            when(users.findById(anyString())).thenAnswer(call -> {
                String id = call.getArgument(0);
                return jdbc.query("SELECT id FROM user_account WHERE id = ? AND status = 'ACTIVE'",
                        (rs, row) -> new UserAccount(id, "Synthetic account", null, null), id).stream().findFirst();
            });
            return users;
        }

        @Bean
        AuditLogRepository auditLogs(JdbcTemplate jdbc) {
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
        SecurityFilterChain authenticatedRoutes(HttpSecurity http) throws Exception {
            return http.authorizeHttpRequests(auth -> auth.anyRequest().authenticated()).build();
        }
    }
}
