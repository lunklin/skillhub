package com.iflytek.skillhub.service.governance.ingest;

import com.iflytek.skillhub.auth.rbac.PlatformPrincipal;
import com.iflytek.skillhub.domain.audit.AuditLogService;
import com.iflytek.skillhub.domain.governance.ingest.GovernanceIngestRepository;
import com.iflytek.skillhub.domain.governance.ingest.GovernanceIngestRepository.Delegation;
import com.iflytek.skillhub.domain.governance.ingest.GovernanceSource;
import com.iflytek.skillhub.domain.governance.ingest.GovernanceSource.Classification;
import com.iflytek.skillhub.domain.governance.ingest.GovernanceSource.Credential;
import com.iflytek.skillhub.domain.governance.ingest.RunEvent.Evidence;
import com.iflytek.skillhub.domain.governance.ingest.RunEvent.VersionRef;
import com.iflytek.skillhub.observability.RequestIdAccessor;
import com.iflytek.skillhub.repository.GovernanceIngestHealthQueryRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static com.iflytek.skillhub.domain.governance.ingest.GovernanceFailure.Reason.*;

@Service
public class GovernanceSources {
    public static final String MANAGE_SCOPE = "governance:source:manage";
    private static final Duration MAX_CREDENTIAL_LIFETIME = Duration.ofDays(90);

    private final GovernanceIngestRepository repository;
    private final GovernanceIngestHealthQueryRepository query;
    private final GovernanceIngestSettings settings;
    private final Clock clock;
    private final AuditLogService audit;
    private final RequestIdAccessor requestId;

    public GovernanceSources(GovernanceIngestRepository repository, GovernanceIngestHealthQueryRepository query,
                             GovernanceIngestSettings settings, Clock clock, AuditLogService audit,
                             RequestIdAccessor requestId) {
        this.repository = repository;
        this.query = query;
        this.settings = settings;
        this.clock = clock;
        this.audit = audit;
        this.requestId = requestId;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Listing list(PlatformPrincipal principal, int page, int size) {
        String operator = operator(principal);
        if (page < 0 || size < 1 || size > 100) {
            throw INVALID_INPUT.failure();
        }
        String registry = registry();
        if (!repository.hasDelegation(registry, operator)) {
            throw FORBIDDEN.failure();
        }
        var items = repository.managedSources(registry, operator, (long) page * size, size).stream().map(this::summary).toList();
        return new Listing(items, repository.managedSourceCount(registry, operator), page, size);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Details get(PlatformPrincipal principal, String sourceId) {
        return details(managed(principal, sourceId, false));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Details register(PlatformPrincipal principal, Registration registration) {
        String operator = operator(principal);
        String registry = registry();
        var grant = repository.delegation(registry, registration.namespace(), operator)
                .orElseThrow(RESOURCE_UNAVAILABLE::failure);
        requirePolicy(grant, registration.classification(), registration.maxEvidence(), registration.supportsPause());
        List<VersionRef> versions = registration.versions();
        if (versions.isEmpty() || versions.size() > 64 || versions.stream().distinct().count() != versions.size()
                || versions.stream().anyMatch(version -> !registry.equals(version.assetRef().registryId()))) {
            throw INVALID_INPUT.failure();
        }
        var source = new GovernanceSource(0, registration.sourceId(), registry, grant.namespaceId(), registration.namespace(),
                grant.namespaceActive(), false, registration.classification(), registration.maxEvidence(),
                registration.supportsPause(), List.copyOf(versions));
        long id = repository.register(source, operator).orElseThrow(() -> repository
                .managedSource(registry, source.sourceId(), operator, false).isPresent()
                ? CONFLICT.failure() : RESOURCE_UNAVAILABLE.failure());
        audit(operator, "GOVERNANCE_SOURCE_REGISTERED", id, null);
        return details(repository.source(id, false).orElseThrow());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Details setEnabled(PlatformPrincipal principal, String sourceId, boolean enabled) {
        GovernanceSource source = managed(principal, sourceId, true);
        if (enabled) {
            var grant = repository.delegation(registry(), source.namespace(), principal.userId()).orElseThrow(RESOURCE_UNAVAILABLE::failure);
            requirePolicy(grant, source.classification(), source.maxEvidence(), source.supportsPause());
            if (source.classification() != Classification.L1) {
                throw FORBIDDEN.failure();
            }
        }
        if (source.enabled() != enabled) {
            repository.setEnabled(source.id(), enabled);
            audit(principal.userId(), enabled ? "GOVERNANCE_SOURCE_ENABLED" : "GOVERNANCE_SOURCE_DISABLED", source.id(), null);
        }
        return details(repository.source(source.id(), false).orElseThrow());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public IssuedCredential rotate(PlatformPrincipal principal, String sourceId, Instant expiresAt) {
        GovernanceSource source = managed(principal, sourceId, true);
        var grant = repository.delegation(registry(), source.namespace(), principal.userId()).orElseThrow(RESOURCE_UNAVAILABLE::failure);
        requirePolicy(grant, source.classification(), source.maxEvidence(), source.supportsPause());
        if (source.classification() != Classification.L1) {
            throw FORBIDDEN.failure();
        }
        Instant now = now();
        Instant expiration = expiresAt.truncatedTo(ChronoUnit.MICROS);
        if (!expiration.isAfter(now) || expiration.isAfter(now.plus(MAX_CREDENTIAL_LIFETIME))) {
            throw INVALID_INPUT.failure();
        }
        if (principal.tokenExpiresAt() != null && expiration.isAfter(principal.tokenExpiresAt())) {
            throw FORBIDDEN.failure();
        }
        String secret = SourceToken.issue();
        var credential = new Credential(source.id(), UUID.randomUUID().toString(), expiration, null);
        repository.rotateCredential(credential, SourceToken.hash(secret), now);
        audit(principal.userId(), "GOVERNANCE_SOURCE_CREDENTIAL_ROTATED", source.id(), credential.credentialId());
        return new IssuedCredential(credential(credential), secret);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CredentialState revoke(PlatformPrincipal principal, String sourceId, String credentialId) {
        GovernanceSource source = managed(principal, sourceId, true);
        var credential = repository.revokeCredential(source.id(), credentialId, now()).orElseThrow(RESOURCE_UNAVAILABLE::failure);
        audit(principal.userId(), "GOVERNANCE_SOURCE_CREDENTIAL_REVOKED", source.id(), credential.credentialId());
        return credential(credential);
    }

    private GovernanceSource managed(PlatformPrincipal principal, String sourceId, boolean lock) {
        String operator = operator(principal);
        return repository.managedSource(registry(), sourceId, operator, lock).orElseThrow(RESOURCE_UNAVAILABLE::failure);
    }

    public static String operator(PlatformPrincipal principal) {
        if (principal == null || principal.userId() == null) {
            throw UNAUTHENTICATED.failure();
        }
        if (principal.tokenCapabilities() != null && !principal.tokenCapabilities().contains(MANAGE_SCOPE)) {
            throw FORBIDDEN.failure();
        }
        return principal.userId();
    }

    private static void requirePolicy(Delegation grant, Classification classification, Evidence evidence, boolean supportsPause) {
        if (!grant.namespaceActive() || (classification == Classification.L1 && !grant.l1Allowed())
                || !grant.maxEvidence().permits(evidence) || (supportsPause && !grant.supportsPause())) {
            throw FORBIDDEN.failure();
        }
    }

    private String registry() {
        if (settings.registryId() == null || settings.registryId().isBlank()) {
            throw TEMPORARY_UNAVAILABLE.failure();
        }
        return settings.registryId();
    }

    private Details details(GovernanceSource source) {
        Instant now = clock.instant();
        var health = query.health(source.id(), now.minus(settings.ingest().incompleteAfter()));
        CredentialState credential = repository.currentCredential(source.id()).map(this::credential).orElse(null);
        var connectionState = health.accepted() > 0 ? ConnectionState.OBSERVED
                : credential != null && credential.expiresAt().isAfter(now) && source.enabled()
                && source.namespaceActive() && settings.ingest().enabled()
                ? ConnectionState.AWAITING_EVENTS : ConnectionState.NOT_CONNECTED;
        return new Details(summary(source), credential, connectionState, health, null, null);
    }

    private SourceSummary summary(GovernanceSource source) {
        return new SourceSummary(source.sourceId(), source.registryId(), source.namespace(), source.enabled(),
                source.namespaceActive() && source.enabled() && settings.ingest().enabled(), source.classification(),
                source.maxEvidence(), source.supportsPause(), source.versions());
    }

    private void audit(String operator, String action, long sourceKey, String credentialId) {
        // The credential ID is server-generated and is only a locator. No credential material enters audit.
        String detail = credentialId == null ? null : "{\"credentialId\":\"" + credentialId + "\"}";
        audit.record(operator, action, "GOVERNANCE_SOURCE", sourceKey, requestId.current(), null, null, detail);
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private CredentialState credential(Credential credential) {
        return new CredentialState(credential.credentialId(), credential.expiresAt(), credential.revokedAt());
    }

    public record Registration(String sourceId, String namespace, Classification classification, Evidence maxEvidence,
                               boolean supportsPause, List<VersionRef> versions) {}
    public record SourceSummary(String sourceId, String registryId, String namespace, boolean enabled, boolean intakeEnabled,
                          Classification classification, Evidence maxEvidence, boolean supportsPause, List<VersionRef> versions) {}
    public record Listing(List<SourceSummary> items, long total, int page, int size) {}
    public enum ConnectionState { NOT_CONNECTED, AWAITING_EVENTS, OBSERVED }
    public record Details(SourceSummary source, CredentialState credential, ConnectionState connectionState,
                          GovernanceIngestHealthQueryRepository.Health health, Double coverageRate, Integer clientQueueDepth) {}
    public record CredentialState(String credentialId, Instant expiresAt, Instant revokedAt) {}
    public record IssuedCredential(CredentialState credential, String token) {
        @Override
        public String toString() {
            return "IssuedCredential[" + credential.credentialId() + "]";
        }
    }
}
