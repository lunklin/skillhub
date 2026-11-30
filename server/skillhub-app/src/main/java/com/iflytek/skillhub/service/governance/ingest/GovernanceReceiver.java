package com.iflytek.skillhub.service.governance.ingest;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectWriter;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.iflytek.skillhub.domain.governance.ingest.GovernanceIngestRepository;
import com.iflytek.skillhub.domain.governance.ingest.GovernanceIngestRepository.AcceptedEvent;
import com.iflytek.skillhub.domain.governance.ingest.GovernanceIngestRepository.Actor;
import com.iflytek.skillhub.domain.governance.ingest.GovernanceIngestRepository.Receipt;
import com.iflytek.skillhub.domain.governance.ingest.GovernanceIngestVersionAuthority;
import com.iflytek.skillhub.domain.governance.ingest.GovernanceSource;
import com.iflytek.skillhub.domain.governance.ingest.GovernanceSource.Credential;
import com.iflytek.skillhub.domain.governance.ingest.RunEvent;
import com.iflytek.skillhub.domain.governance.ingest.RunProjection;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static com.iflytek.skillhub.domain.governance.ingest.GovernanceFailure.Reason.*;

@Service
public class GovernanceReceiver {
    private static final int MAX_ANCESTRY_DEPTH = 64;

    private final GovernanceIngestRepository repository;
    private final GovernanceIngestVersionAuthority authority;
    private final GovernanceIngestSettings settings;
    private final Clock clock;
    private final ObjectWriter canonical;

    public GovernanceReceiver(GovernanceIngestRepository repository, Optional<GovernanceIngestVersionAuthority> authority,
                              GovernanceIngestSettings settings, Clock clock, ObjectMapper mapper) {
        this.repository = repository;
        this.authority = authority.orElse((source, versionRef, resolvedVersion) -> Optional.empty());
        this.settings = settings;
        this.clock = clock;
        this.canonical = mapper.copy().configure(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY, true)
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS).writerFor(RunEvent.class);
    }

    public Credential identify(String tokenHash) {
        return repository.credentialByHash(settings.registryId(), tokenHash).orElseThrow(UNAUTHENTICATED::failure);
    }

    public void preflight(Credential candidate) {
        GovernanceSource source = repository.source(candidate.sourceKey(), false).orElseThrow(UNAUTHENTICATED::failure);
        requireCurrentCredential(source, candidate);
        source.requireEnabled();
        if (!repository.takeRateSlot(source.id(), settings.ingest().requestsPerMinute())) {
            throw RATE_LIMITED.failure();
        }
    }

    /**
     * The source row is the common serialization point for intake, enable/disable, and
     * rotation/revocation. The credential is re-read in a new statement after acquiring it.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Receipt receive(Credential candidate, String tokenHash, RunEvent event, String requestId) {
        if (!settings.ingest().enabled()) {
            throw INGEST_DISABLED.failure();
        }
        GovernanceSource source = repository.source(candidate.sourceKey(), true).orElseThrow(UNAUTHENTICATED::failure);
        Credential current = identify(tokenHash);
        if (!current.equals(candidate)) {
            throw UNAUTHENTICATED.failure();
        }
        requireCurrentCredential(source, current);
        source.requireEnabled();
        source.authorize(event);
        if (event.occurredAt().isAfter(clock.instant().plus(settings.ingest().maxFutureSkew()))) {
            throw INVALID_INPUT.failure();
        }
        if (authority.verify(source, event.versionRef(), event.resolvedVersion()).filter(version -> version.matches(event)).isEmpty()) {
            throw RESOURCE_UNAVAILABLE.failure();
        }

        String hash = canonicalHash(event);
        var actor = new Actor("service", source.sourceId());
        var duplicate = repository.acceptedEvent(source.id(), event.eventId());
        if (duplicate.isPresent()) {
            return replay(source, actor, hash, duplicate.get());
        }

        var events = new ArrayList<>(repository.runEvents(source.id(), event.runId()));
        if (!events.isEmpty() && (!event.sameRunIdentity(events.getFirst())
                || repository.runLink(source.id(), event.runId()).filter(link -> actor.equals(link.actor())).isEmpty())) {
            throw CONFLICT.failure();
        }
        if (events.size() >= settings.ingest().maxEventsPerRun()) {
            throw CONFLICT.failure();
        }
        validateAncestry(source.id(), actor, event);

        Instant receivedAt = clock.instant().truncatedTo(ChronoUnit.MICROS);
        var receipt = new Receipt(1, UUID.randomUUID().toString(), source.sourceId(), event.eventId(), event.runId(),
                event.sequence(), receivedAt);
        var entry = new AcceptedEvent(receipt, event, hash, actor, source.classification());
        if (!repository.append(source.id(), entry, requestId)) {
            return repository.acceptedEvent(source.id(), event.eventId()).map(prior -> replay(source, actor, hash, prior))
                    .orElseThrow(CONFLICT::failure);
        }
        events.add(event);
        events.sort(Comparator.comparingLong(RunEvent::sequence));
        repository.project(source.id(), events.getFirst(), RunProjection.replay(events));
        return receipt;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void rebuildRun(long sourceKey, String runId) {
        repository.source(sourceKey, true).orElseThrow(RESOURCE_UNAVAILABLE::failure);
        var events = repository.runEvents(sourceKey, runId);
        if (events.isEmpty()) {
            throw RESOURCE_UNAVAILABLE.failure();
        }
        repository.project(sourceKey, events.getFirst(), RunProjection.replay(events));
    }

    private Receipt replay(GovernanceSource source, Actor actor, String hash, AcceptedEvent prior) {
        if (!prior.contentHash().equals(hash) || !prior.actor().equals(actor)
                || prior.classification() != source.classification()) {
            throw CONFLICT.failure();
        }
        repository.count(source.id(), "REPLAYED");
        return prior.receipt();
    }

    private void requireCurrentCredential(GovernanceSource source, Credential credential) {
        if (!settings.registryId().equals(source.registryId()) || !credential.validAt(clock.instant())) {
            throw UNAUTHENTICATED.failure();
        }
    }

    private void validateAncestry(long sourceKey, Actor actor, RunEvent event) {
        if (event.rootRunId() == null) {
            return;
        }
        var declaredRoot = repository.runLink(sourceKey, event.rootRunId());
        if (declaredRoot.isPresent() && (declaredRoot.get().parentRunId() != null
                || !event.namespace().equals(declaredRoot.get().namespace()) || !actor.equals(declaredRoot.get().actor()))) {
            throw RESOURCE_UNAVAILABLE.failure();
        }
        var visited = new HashSet<String>();
        visited.add(event.runId());
        String ancestor = event.parentRunId();
        for (int depth = 1; ancestor != null; depth++) {
            if (depth > MAX_ANCESTRY_DEPTH || !visited.add(ancestor)) {
                throw INVALID_INPUT.failure();
            }
            var link = repository.runLink(sourceKey, ancestor);
            if (link.isEmpty()) {
                return;
            }
            var parent = link.get();
            String root = parent.rootRunId() == null ? ancestor : parent.rootRunId();
            if (!event.namespace().equals(parent.namespace()) || !actor.equals(parent.actor())
                    || !Objects.equals(root, event.rootRunId())) {
                throw RESOURCE_UNAVAILABLE.failure();
            }
            ancestor = parent.parentRunId();
        }
    }

    private String canonicalHash(RunEvent event) {
        try {
            return SourceToken.sha256(canonical.writeValueAsBytes(event));
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Unable to encode validated event");
        }
    }
}
