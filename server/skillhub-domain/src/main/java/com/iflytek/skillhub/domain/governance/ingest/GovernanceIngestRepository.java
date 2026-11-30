package com.iflytek.skillhub.domain.governance.ingest;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Persistence used by source management and the source-locked intake transaction. */
public interface GovernanceIngestRepository {
    Optional<GovernanceSource.Credential> currentCredential(long sourceKey);
    Optional<GovernanceSource.Credential> credentialByHash(String registryId, String tokenHash);
    Optional<GovernanceSource> source(long id, boolean lock);
    Optional<GovernanceSource> managedSource(String registryId, String sourceId, String operator, boolean lock);
    Optional<Delegation> delegation(String registryId, String namespace, String operator);
    boolean hasDelegation(String registryId, String operator);
    List<GovernanceSource> managedSources(String registryId, String operator, long offset, int limit);
    long managedSourceCount(String registryId, String operator);
    Optional<Long> register(GovernanceSource source, String operator);
    void setEnabled(long sourceKey, boolean enabled);
    void rotateCredential(GovernanceSource.Credential replacement, String hash, Instant now);
    Optional<GovernanceSource.Credential> revokeCredential(long sourceKey, String credentialId, Instant now);
    boolean takeRateSlot(long sourceKey, int perMinute);

    Optional<AcceptedEvent> acceptedEvent(long sourceKey, String eventId);
    List<RunEvent> runEvents(long sourceKey, String runId);
    Optional<RunLink> runLink(long sourceKey, String runId);
    boolean append(long sourceKey, AcceptedEvent entry, String requestId);
    void project(long sourceKey, RunEvent event, RunProjection projection);
    void count(long sourceKey, String category);

    record Delegation(long namespaceId, boolean namespaceActive, boolean l1Allowed, RunEvent.Evidence maxEvidence,
                      boolean supportsPause) {}
    record Receipt(int schemaVersion, String receiptId, String sourceId, String eventId, String runId,
                   long sequence, @JsonFormat(shape = JsonFormat.Shape.STRING) Instant receivedAt) {}
    record Actor(String kind, String id) {}
    record AcceptedEvent(Receipt receipt, RunEvent event, String contentHash, Actor actor,
                         GovernanceSource.Classification classification) {}
    record RunLink(String namespace, String rootRunId, String parentRunId, Actor actor) {}
}
