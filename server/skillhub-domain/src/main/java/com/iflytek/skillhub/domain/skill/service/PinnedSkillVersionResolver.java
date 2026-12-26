package com.iflytek.skillhub.domain.skill.service;

import com.iflytek.skillhub.domain.namespace.Namespace;
import com.iflytek.skillhub.domain.namespace.NamespaceRepository;
import com.iflytek.skillhub.domain.namespace.NamespaceRole;
import com.iflytek.skillhub.domain.namespace.NamespaceStatus;
import com.iflytek.skillhub.domain.shared.exception.DomainBadRequestException;
import com.iflytek.skillhub.domain.shared.exception.DomainNotFoundException;
import com.iflytek.skillhub.domain.skill.Skill;
import com.iflytek.skillhub.domain.skill.SkillInstallability;
import com.iflytek.skillhub.domain.skill.SkillRepository;
import com.iflytek.skillhub.domain.skill.SkillStatus;
import com.iflytek.skillhub.domain.skill.SkillVersion;
import com.iflytek.skillhub.domain.skill.SkillVersionRepository;
import com.iflytek.skillhub.domain.skill.VisibilityChecker;

import java.util.Map;
import java.util.Set;

/** Resolves the exact published package used for Suite browsing and downloads. */
record PinnedSkillVersionResolver(
        NamespaceRepository namespaceRepository,
        SkillRepository skillRepository,
        SkillVersionRepository skillVersionRepository,
        VisibilityChecker visibilityChecker) {

    record Target(Skill skill, SkillVersion version) {}

    Target resolve(
            String namespaceSlug,
            String skillSlug,
            String versionStr,
            Long skillVersionId,
            Long skillId,
            String currentUserId,
            Map<Long, NamespaceRole> userNsRoles,
            Set<String> platformRoles) {
        Namespace namespace = namespaceRepository.findBySlug(namespaceSlug)
                .orElseThrow(() -> new DomainBadRequestException("error.namespace.slug.notFound", namespaceSlug));
        SkillVersion version = skillVersionRepository.findById(skillVersionId)
                .filter(candidate -> versionStr.equals(candidate.getVersion()))
                .filter(candidate -> skillId == null || skillId.equals(candidate.getSkillId()))
                .orElseThrow(() -> new DomainNotFoundException("error.skill.version.notFound", versionStr));
        Skill skill = skillRepository.findById(version.getSkillId())
                .filter(candidate -> namespace.getId().equals(candidate.getNamespaceId()))
                .filter(candidate -> skillSlug.equals(candidate.getSlug()))
                .filter(candidate -> visibilityChecker.canAccess(candidate, currentUserId, userNsRoles, platformRoles))
                .orElseThrow(() -> new DomainNotFoundException("error.skill.version.notFound", versionStr));

        if (namespace.getStatus() != NamespaceStatus.ACTIVE || skill.getStatus() != SkillStatus.ACTIVE || skill.isHidden()
                || !SkillInstallability.isInstallableVersion(version)) {
            throw new DomainBadRequestException("error.skill.version.notDownloadable", versionStr);
        }
        return new Target(skill, version);
    }
}
