package com.iflytek.skillhub.domain.skill.service;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.iflytek.skillhub.domain.namespace.Namespace;
import com.iflytek.skillhub.domain.namespace.NamespaceMemberRepository;
import com.iflytek.skillhub.domain.namespace.NamespaceRole;
import com.iflytek.skillhub.domain.namespace.NamespaceStatus;
import com.iflytek.skillhub.domain.namespace.NamespaceType;
import com.iflytek.skillhub.domain.review.ReviewSubjectType;
import com.iflytek.skillhub.domain.review.ReviewTask;
import com.iflytek.skillhub.domain.security.ScannerType;
import com.iflytek.skillhub.domain.security.SecurityAuditRepository;
import com.iflytek.skillhub.domain.security.SecurityVerdict;
import com.iflytek.skillhub.domain.shared.exception.DomainForbiddenException;
import com.iflytek.skillhub.domain.skill.Skill;
import com.iflytek.skillhub.domain.skill.SkillFileRepository;
import com.iflytek.skillhub.domain.skill.SkillFingerprint;
import com.iflytek.skillhub.domain.skill.SkillVersion;
import com.iflytek.skillhub.domain.skill.SkillVersionStatus;
import com.iflytek.skillhub.domain.skill.SkillVisibility;
import com.iflytek.skillhub.domain.skill.validation.PackageEntry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Opt-in allowlist for the initial release of exact packages into a single TEAM. */
@Component
public class ManagedSkillSubmission {
    private record Artifact(String version, String fingerprint) {}

    private record Scope(Long namespaceId, String namespace, String author, Long tokenId,
                         String reviewer, Map<String, Artifact> packages) {}

    private final Scope scope;
    private final NamespaceMemberRepository members;
    private final SkillFileRepository files;
    private final SecurityAuditRepository audits;

    public ManagedSkillSubmission(@Value("${skillhub.managed-submission:}") String json,
                                  NamespaceMemberRepository members, SkillFileRepository files,
                                  SecurityAuditRepository audits) {
        this.members = members;
        this.files = files;
        this.audits = audits;
        scope = json.isEmpty() ? null : parse(json);
    }

    private static Scope parse(String json) {
        try {
            Scope value = new ObjectMapper()
                    .enable(com.fasterxml.jackson.core.JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
                    .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
                    .disable(com.fasterxml.jackson.databind.MapperFeature.ALLOW_COERCION_OF_SCALARS)
                    .readValue(json, Scope.class);
            if (value != null && value.namespaceId() != null && value.namespaceId() > 0
                    && value.namespace() != null && value.namespace().matches("[a-z0-9]+(?:-[a-z0-9]+)*")
                    && value.author() != null && !value.author().isBlank()
                    && value.tokenId() != null && value.tokenId() > 0
                    && value.reviewer() != null && !value.reviewer().isBlank()
                    && !value.author().equals(value.reviewer())
                    && value.packages() != null && !value.packages().isEmpty()
                    && value.packages().entrySet().stream().allMatch(entry ->
                            entry.getKey().matches("[a-z0-9]+(?:-[a-z0-9]+)*") && entry.getValue() != null
                            && entry.getValue().version() != null && !entry.getValue().version().isBlank()
                            && entry.getValue().fingerprint() != null
                            && entry.getValue().fingerprint().matches("sha256:[0-9a-f]{64}"))) {
                return value;
            }
        } catch (com.fasterxml.jackson.core.JsonProcessingException ignored) {
            // The deployment config can contain private account identifiers.
        }
        throw new IllegalArgumentException("Invalid managed skill submission configuration");
    }

    public Long namespaceId() {
        return scope.namespaceId();
    }

    public boolean protectsNamespace(String slug) {
        return scope != null && scope.namespace().equals(slug);
    }

    public boolean protectsNamespace(Long id) {
        return scope != null && scope.namespaceId().equals(id);
    }

    public boolean dedicatedAuthor(String actor) {
        return scope != null && scope.author().equals(actor);
    }

    public boolean allowsRoute(String path, Long tokenId) {
        return scope != null && scope.tokenId().equals(tokenId)
                && path.equals("/api/web/skills/" + scope.namespace() + "/publish");
    }

    public void rejectAlternate(Namespace namespace, String actor) {
        rejectAlternate(namespace.getId(), actor);
        if (protectsNamespace(namespace.getSlug())) {
            throw denied();
        }
    }

    public void rejectAlternate(Long namespaceId, String actor) {
        if (protectsNamespace(namespaceId) || dedicatedAuthor(actor)) {
            throw denied();
        }
    }

    public void requireAuthor(Namespace namespace, String actor, Long tokenId, SkillVisibility visibility,
                              Set<String> roles, Set<String> capabilities) {
        if (!protectsNamespace(namespace.getId()) || !protectsNamespace(namespace.getSlug())
                || namespace.getType() != NamespaceType.TEAM || namespace.getStatus() != NamespaceStatus.ACTIVE
                || !dedicatedAuthor(actor) || !scope.tokenId().equals(tokenId)
                || visibility != SkillVisibility.NAMESPACE_ONLY || !Set.of("USER").equals(roles)
                || !Set.of(SkillTokenCapabilityPolicy.SUBMIT).equals(capabilities)
                || members.findByNamespaceIdAndUserId(namespace.getId(), actor)
                        .filter(member -> member.getRole() == NamespaceRole.MEMBER
                                && member.getTeamAutoPublicationGrantId() == null).isEmpty()) {
            throw denied();
        }
    }

    public void requirePackage(String slug, String version, List<PackageEntry> entries) {
        Artifact expected = scope.packages().get(slug);
        if (expected == null || !expected.version().equals(version) || !expected.fingerprint().equals(
                SkillFingerprint.compute(entries.stream()
                        .map(entry -> new SkillFingerprint.FileHash(entry.path(), sha256(entry.content()))).toList()))) {
            throw denied();
        }
    }

    public void requireHumanApproval(Namespace namespace, ReviewTask task, Skill skill, SkillVersion version,
                                     String reviewer) {
        if (!protectsNamespace(namespace.getId()) && !protectsNamespace(namespace.getSlug())) {
            return;
        }
        Artifact expected = scope.packages().get(skill.getSlug());
        if (!protectsNamespace(namespace.getId()) || !protectsNamespace(namespace.getSlug())
                || !scope.reviewer().equals(reviewer) || !dedicatedAuthor(task.getSubmittedBy())
                || !dedicatedAuthor(skill.getOwnerId()) || !Objects.equals(skill.getNamespaceId(), namespace.getId())
                || !Objects.equals(task.getSkillId(), skill.getId())
                || !Objects.equals(task.getSkillVersionId(), version.getId())
                || !Objects.equals(version.getSkillId(), skill.getId())
                || task.getSubjectType() != ReviewSubjectType.SKILL_VERSION || !task.isManagedSubmission()
                || task.getRequestedVisibility() != null || version.getRequestedVisibility() != SkillVisibility.NAMESPACE_ONLY
                || skill.getVisibility() != SkillVisibility.NAMESPACE_ONLY
                || version.getStatus() != SkillVersionStatus.PENDING_REVIEW
                || expected == null || !expected.version().equals(version.getVersion())
                || !expected.fingerprint().equals(SkillFingerprint.compute(files.findByVersionId(version.getId()).stream()
                        .map(file -> new SkillFingerprint.FileHash(file.getFilePath(), file.getSha256())).toList()))
                || audits.findLatestActiveByVersionIdAndScannerType(version.getId(), ScannerType.SKILL_SCANNER)
                        .filter(audit -> audit.getScannedAt() != null && audit.getScanId() != null
                                && !audit.getScanId().isBlank() && audit.getFailureReason() == null
                                && !audit.getScannedAt().isBefore(task.getSubmittedAt())
                                && audit.getVerdict() == SecurityVerdict.SAFE && Boolean.TRUE.equals(audit.getIsSafe()))
                        .isEmpty()) {
            throw denied();
        }
    }

    public static DomainForbiddenException denied() {
        return new DomainForbiddenException("review.no_permission");
    }

    private static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }
}
