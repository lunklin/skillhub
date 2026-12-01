package com.iflytek.skillhub.service.governance.runs;

import com.iflytek.skillhub.auth.rbac.PlatformPrincipal;
import com.iflytek.skillhub.domain.governance.CatalogAsset.VersionRef;
import com.iflytek.skillhub.domain.governance.feedback.RunFeedback.Anchor;
import com.iflytek.skillhub.domain.governance.feedback.RunFeedback.RunRef;
import com.iflytek.skillhub.domain.user.UserAccountRepository;
import com.iflytek.skillhub.governance.catalog.RunTargetVersionReader;
import com.iflytek.skillhub.governance.catalog.RunTargetVersionReader.VisibleVersion;
import com.iflytek.skillhub.service.governance.ingest.GovernanceIngestSettings;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import static com.iflytek.skillhub.domain.governance.CatalogAsset.validId;
import static com.iflytek.skillhub.domain.governance.ingest.GovernanceFailure.Reason.*;

@Component
public class GovernanceRunAccess {
    static final String READ = "governance:run:read";
    static final String WRITE_FEEDBACK = "governance:feedback:write";

    private final UserAccountRepository users;
    private final RunTargetVersionReader versions;
    private final RunReadQueryRepository query;
    private final GovernanceIngestSettings settings;
    private final Clock clock;
    private final boolean enabled;

    GovernanceRunAccess(UserAccountRepository users, RunTargetVersionReader versions, RunReadQueryRepository query,
                        GovernanceIngestSettings settings, Clock clock,
                        @Value("${skillhub.governance.run-read.enabled:false}") boolean enabled) {
        this.users = users;
        this.versions = versions;
        this.query = query;
        this.settings = settings;
        this.clock = clock;
        this.enabled = enabled;
    }

    String actor(PlatformPrincipal principal, String scope) {
        if (principal == null || !active(principal.userId())) {
            throw UNAUTHENTICATED.failure();
        }
        if ("api_token".equals(principal.oauthProvider()) && (principal.tokenCapabilities() == null
                || !principal.tokenCapabilities().contains(scope))) {
            throw FORBIDDEN.failure();
        }
        if (!enabled || !validId(registry())) {
            throw TEMPORARY_UNAVAILABLE.failure();
        }
        return principal.userId();
    }

    boolean active(String actor) {
        return actor != null && !actor.isBlank() && users.findById(actor).filter(user -> user.isActive()).isPresent();
    }

    String registry() {
        return settings.registryId();
    }

    boolean intakeEnabled() {
        return settings.ingest().enabled();
    }

    Instant incompleteBefore(Instant now) {
        return now.minus(settings.ingest().incompleteAfter());
    }

    Optional<RunReadQueryRepository.RunRow> run(RunRef ref, String actor) {
        return query.find(registry(), actor, ref, incompleteBefore(clock.instant()))
                .filter(row -> visible(row, actor, new HashMap<>()));
    }

    boolean visible(RunReadQueryRepository.RunRow run, String actor, Map<VersionRef, Optional<VisibleVersion>> cache) {
        return visible(run.version(), run.namespace(), run.resolvedVersion(), actor, cache);
    }

    boolean visible(VersionRef ref, String namespace, String resolvedVersion, String actor,
                    Map<VersionRef, Optional<VisibleVersion>> cache) {
        return cache.computeIfAbsent(ref, key -> versions.find(key, actor))
                .filter(version -> namespace.equals(version.namespace())
                        && Objects.equals(resolvedVersion, version.resolvedVersion())).isPresent();
    }

    boolean sourceVersionVisible(RunReadQueryRepository.SourceVersion source, String actor) {
        return versions.find(source.ref(), actor)
                .filter(version -> !version.deleted() && source.namespace().equals(version.namespace())).isPresent();
    }

    Anchor versionAnchor(VersionRef ref, String actor) {
        if (!registry().equals(ref.assetRef().registryId())) {
            throw RESOURCE_UNAVAILABLE.failure();
        }
        return versions.find(ref, actor).flatMap(version -> query.namespaceId(version.namespace()))
                .map(namespaceId -> new Anchor(namespaceId, ref, null)).orElseThrow(RESOURCE_UNAVAILABLE::failure);
    }
}
