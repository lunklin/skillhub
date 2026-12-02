package com.iflytek.skillhub.domain.skill.service;

import com.iflytek.skillhub.domain.namespace.Namespace;
import com.iflytek.skillhub.domain.review.ReviewSubjectType;
import com.iflytek.skillhub.domain.review.ReviewTask;
import com.iflytek.skillhub.domain.security.ScannerType;
import com.iflytek.skillhub.domain.security.SecurityAudit;
import com.iflytek.skillhub.domain.security.SecurityAuditRepository;
import com.iflytek.skillhub.domain.security.SecurityVerdict;
import com.iflytek.skillhub.domain.shared.exception.DomainForbiddenException;
import com.iflytek.skillhub.domain.skill.Skill;
import com.iflytek.skillhub.domain.skill.SkillFile;
import com.iflytek.skillhub.domain.skill.SkillFileRepository;
import com.iflytek.skillhub.domain.skill.SkillFingerprint;
import com.iflytek.skillhub.domain.skill.SkillVersion;
import com.iflytek.skillhub.domain.skill.SkillVersionStatus;
import com.iflytek.skillhub.domain.skill.SkillVisibility;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ManagedSkillSubmissionTest {
    private static final String HASH = "a".repeat(64);
    private static final String SETTINGS = """
            {"namespaceId":3,"namespace":"release-team","author":"author","tokenId":7,
             "reviewer":"reviewer","packages":{"fixture":{"version":"1.0.0",
             "fingerprint":"%s"}}}
            """.formatted(SkillFingerprint.compute(List.of(new SkillFingerprint.FileHash("SKILL.md", HASH))));

    @Test
    void invalidConfigurationFailsClosed() {
        for (String config : List.of(" ", "null",
                SETTINGS.replace("\"namespaceId\":3", "\"namespaceId\":3.0"),
                SETTINGS.replace("\"namespaceId\":3", "\"namespaceId\":3,\"namespaceId\":4"),
                SETTINGS.replace("\"reviewer\":\"reviewer\"", "\"reviewer\":\"author\""))) {
            assertThrows(IllegalArgumentException.class, () -> new ManagedSkillSubmission(config, null, null, null));
        }
    }

    @Test
    void requiresManagedProvenanceAndCurrentSafeScanForIndependentApproval() {
        var files = mock(SkillFileRepository.class);
        var audits = mock(SecurityAuditRepository.class);
        var policy = new ManagedSkillSubmission(SETTINGS, null, files, audits);
        var namespace = mock(Namespace.class);
        when(namespace.getId()).thenReturn(3L);
        when(namespace.getSlug()).thenReturn("release-team");
        var skill = mock(Skill.class);
        when(skill.getId()).thenReturn(10L);
        when(skill.getSlug()).thenReturn("fixture");
        when(skill.getNamespaceId()).thenReturn(3L);
        when(skill.getOwnerId()).thenReturn("author");
        when(skill.getVisibility()).thenReturn(SkillVisibility.NAMESPACE_ONLY);
        var version = mock(SkillVersion.class);
        when(version.getId()).thenReturn(12L);
        when(version.getSkillId()).thenReturn(10L);
        when(version.getVersion()).thenReturn("1.0.0");
        when(version.getStatus()).thenReturn(SkillVersionStatus.PENDING_REVIEW);
        when(version.getRequestedVisibility()).thenReturn(SkillVisibility.NAMESPACE_ONLY);
        var task = mock(ReviewTask.class);
        var submitted = Instant.parse("2026-03-18T12:00:00.016500Z");
        when(task.getSubmittedAt()).thenReturn(submitted);
        when(task.getSkillId()).thenReturn(10L);
        when(task.getSkillVersionId()).thenReturn(12L);
        when(task.getSubmittedBy()).thenReturn("author");
        when(task.getSubjectType()).thenReturn(ReviewSubjectType.SKILL_VERSION);
        var file = mock(SkillFile.class);
        when(file.getFilePath()).thenReturn("SKILL.md");
        when(file.getSha256()).thenReturn(HASH);
        when(files.findByVersionId(12L)).thenReturn(List.of(file));

        assertThrows(DomainForbiddenException.class,
                () -> policy.requireHumanApproval(namespace, task, skill, version, "reviewer"));
        when(task.isManagedSubmission()).thenReturn(true);
        assertThrows(DomainForbiddenException.class,
                () -> policy.requireHumanApproval(namespace, task, skill, version, "reviewer"));

        var audit = mock(SecurityAudit.class);
        when(audits.findLatestActiveByVersionIdAndScannerType(12L, ScannerType.SKILL_SCANNER))
                .thenReturn(Optional.of(audit));
        when(audit.getScanId()).thenReturn("scan-12");
        when(audit.getScannedAt()).thenReturn(submitted.minusNanos(100));
        when(audit.getVerdict()).thenReturn(SecurityVerdict.SAFE);
        when(audit.getIsSafe()).thenReturn(true);
        assertThrows(DomainForbiddenException.class,
                () -> policy.requireHumanApproval(namespace, task, skill, version, "reviewer"));
        when(audit.getScannedAt()).thenReturn(submitted.plusNanos(100));
        when(audit.getVerdict()).thenReturn(SecurityVerdict.DANGEROUS);
        assertThrows(DomainForbiddenException.class,
                () -> policy.requireHumanApproval(namespace, task, skill, version, "reviewer"));
        when(audit.getVerdict()).thenReturn(SecurityVerdict.SAFE);
        assertThrows(DomainForbiddenException.class,
                () -> policy.requireHumanApproval(namespace, task, skill, version, "author"));
        assertDoesNotThrow(() -> policy.requireHumanApproval(namespace, task, skill, version, "reviewer"));
    }
}
