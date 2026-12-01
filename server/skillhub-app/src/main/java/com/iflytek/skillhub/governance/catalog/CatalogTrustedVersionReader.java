package com.iflytek.skillhub.governance.catalog;

import static com.iflytek.skillhub.domain.governance.CatalogAsset.*;

import com.iflytek.skillhub.domain.namespace.NamespaceMember;
import com.iflytek.skillhub.domain.namespace.NamespaceMemberRepository;
import com.iflytek.skillhub.domain.namespace.NamespaceRepository;
import com.iflytek.skillhub.domain.namespace.NamespaceStatus;
import com.iflytek.skillhub.domain.shared.exception.LocalizedDomainException;
import com.iflytek.skillhub.domain.skill.SkillRepository;
import com.iflytek.skillhub.domain.skill.SkillStatus;
import com.iflytek.skillhub.domain.skill.service.SkillQueryService;
import com.iflytek.skillhub.domain.suite.SkillSuiteQueryService;
import com.iflytek.skillhub.domain.user.UserAccountRepository;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Verifies fixed versions against the catalog and native authorities. Source credentials and scope are verified by the ingest caller. */
@Service
public class CatalogTrustedVersionReader {
    private final CatalogService catalog;
    private final CatalogQueryRepository projection;
    private final NamespaceMemberRepository members;
    private final UserAccountRepository users;
    private final NamespaceRepository namespaces;
    private final SkillQueryService skills;
    private final SkillRepository skillRepository;
    private final CatalogNativeSkillSnapshot skillSnapshots;
    private final SkillSuiteQueryService suites;

    public CatalogTrustedVersionReader(CatalogService catalog, CatalogQueryRepository projection,
            NamespaceMemberRepository members, UserAccountRepository users, NamespaceRepository namespaces,
            SkillQueryService skills, SkillRepository skillRepository, CatalogNativeSkillSnapshot skillSnapshots,
            SkillSuiteQueryService suites) {
        this.catalog = catalog;
        this.projection = projection;
        this.members = members;
        this.users = users;
        this.namespaces = namespaces;
        this.skills = skills;
        this.skillRepository = skillRepository;
        this.skillSnapshots = skillSnapshots;
        this.suites = suites;
    }

    /**
     * The user ID must come from trusted source policy, never directly from the incoming event.
     * Empty means absent, inaccessible, unavailable or unverifiable. Supplied claims must match
     * their own authoritative field. Drafts and source-only actors have no implicit asset grant.
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Optional<VerifiedVersion> verify(VersionRef ref, String namespace, String resolvedVersion,
                                             String authorizedUserId, SourceSnapshot claims) {
        return verify(ref, namespace, resolvedVersion, authorizedUserId, claims, false);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<VerifiedVersion> verifyForIntake(VersionRef ref, String namespace, String resolvedVersion,
                                                    String authorizedUserId) {
        return verify(ref, namespace, resolvedVersion, authorizedUserId, null, true);
    }

    private Optional<VerifiedVersion> verify(VersionRef ref, String namespace, String resolvedVersion,
                                            String authorizedUserId, SourceSnapshot claims, boolean lockForIntake) {
        if (ref == null || ref.assetRef() == null || ref.assetRef().assetType() == null || authorizedUserId == null
                || !catalog.readyFor(ref.assetRef().registryId()) || !validId(ref.assetRef().stableId())
                || !fixedId(ref.immutableVersionId()) || namespace == null || resolvedVersion == null
                || users.findById(authorizedUserId).filter(user -> user.isActive()).isEmpty()) {
            return Optional.empty();
        }
        var asset = projection.asset(ref.assetRef(), authorizedUserId).orElse(null);
        if (asset == null || !namespace.equals(asset.namespace())) {
            return Optional.empty();
        }
        if (lockForIntake && asset.sourceMode() == SourceMode.native_registry && ref.assetRef().assetType() == Type.skill
                && !projection.lockNativeSkillVersion(ref)) {
            return Optional.empty();
        }
        var version = projection.version(asset, authorizedUserId, ref.immutableVersionId()).orElse(null);
        if (version == null || !resolvedVersion.equals(version.resolvedVersion())) {
            return Optional.empty();
        }
        if (asset.sourceMode() == SourceMode.external) {
            if (version.governanceState() != State.approved
                    || !catalog.matchesExternalObservation(asset, version, false)) {
                return Optional.empty();
            }
            return verified(ref, namespace, resolvedVersion, claims, version.sourceSnapshot());
        }
        if (asset.sourceMode() == SourceMode.descriptor) {
            return version.governanceState() == State.approved
                    ? verified(ref, namespace, resolvedVersion, claims, version.sourceSnapshot()) : Optional.empty();
        }
        if (asset.sourceMode() != SourceMode.native_registry || !"PUBLISHED".equals(version.nativeState())) {
            return Optional.empty();
        }
        var roles = members.findByUserId(authorizedUserId).stream()
                .collect(Collectors.toMap(NamespaceMember::getNamespaceId, NamespaceMember::getRole));
        SourceSnapshot snapshot;
        try {
            long nativeId = Long.parseLong(ref.immutableVersionId());
            if (ref.assetRef().assetType() == Type.skill) {
                long skillId = Long.parseLong(ref.assetRef().stableId());
                var nativeSkill = skillRepository.findById(skillId).orElse(null);
                if (nativeSkill == null || nativeSkill.isHidden() || nativeSkill.getStatus() != SkillStatus.ACTIVE
                        || namespaces.findById(nativeSkill.getNamespaceId()).filter(
                            space -> space.getStatus() == NamespaceStatus.ACTIVE && namespace.equals(space.getSlug())).isEmpty()) {
                    return Optional.empty();
                }
                var exact = skills.resolveVersionById(nativeId, authorizedUserId, roles, Set.of());
                if (!ref.assetRef().stableId().equals(exact.skillId().toString())
                        || !namespace.equals(exact.namespace()) || !resolvedVersion.equals(exact.version())) {
                    return Optional.empty();
                }
                snapshot = skillSnapshots.load(nativeId);
                if (snapshot.packageFingerprint() == null || !snapshot.packageFingerprint().equals(exact.fingerprint())) {
                    return Optional.empty();
                }
            } else if (ref.assetRef().assetType() == Type.suite && asset.nativeLocation() != null) {
                var exact = suites.getDetailByVersionId(
                        namespace, asset.nativeLocation().slug(), nativeId, authorizedUserId, roles, Set.of());
                if (!exact.available() || exact.namespace().getStatus() != NamespaceStatus.ACTIVE
                        || !ref.assetRef().stableId().equals(exact.suite().getId().toString())) {
                    return Optional.empty();
                }
                snapshot = new SourceSnapshot(null, null, null);
            } else {
                return Optional.empty();
            }
        } catch (LocalizedDomainException | NumberFormatException unavailable) {
            return Optional.empty();
        }
        return verified(ref, namespace, resolvedVersion, claims, snapshot);
    }

    private Optional<VerifiedVersion> verified(VersionRef ref, String namespace, String resolvedVersion,
                                               SourceSnapshot claims, SourceSnapshot snapshot) {
        if (claims != null && (!matches(claims.externalRevision(), snapshot.externalRevision())
                || !matches(claims.packageFingerprint(), snapshot.packageFingerprint())
                || !matches(claims.complianceSnapshotDigest(), snapshot.complianceSnapshotDigest()))) {
            return Optional.empty();
        }
        return Optional.of(new VerifiedVersion(ref, namespace, resolvedVersion, snapshot));
    }

    private boolean matches(String claim, String authoritative) {
        return claim == null || Objects.equals(claim, authoritative);
    }

    public record VerifiedVersion(VersionRef versionRef, String namespace, String resolvedVersion, SourceSnapshot snapshot) {}
}
