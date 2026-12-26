package com.iflytek.skillhub.service;

import com.iflytek.skillhub.auth.rbac.PlatformPrincipal;
import com.iflytek.skillhub.domain.namespace.Namespace;
import com.iflytek.skillhub.domain.namespace.NamespaceAccessService;
import com.iflytek.skillhub.domain.namespace.NamespaceRepository;
import com.iflytek.skillhub.domain.namespace.NamespaceType;
import com.iflytek.skillhub.domain.shared.exception.DomainForbiddenException;
import com.iflytek.skillhub.domain.shared.exception.DomainNotFoundException;
import com.iflytek.skillhub.domain.skill.Skill;
import com.iflytek.skillhub.domain.skill.SkillRepository;
import com.iflytek.skillhub.domain.skill.SkillOwnerAccessPolicy;
import com.iflytek.skillhub.domain.skill.service.SkillHardDeleteService;
import com.iflytek.skillhub.search.SearchIndexService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

/**
 * Orchestrates the API-facing hard-delete flow for whole skills.
 */
@Service
public class SkillDeleteAppService {
    private final SkillOwnerAccessPolicy ownerAccess;

    public record DeleteResult(Long skillId, String namespace, String slug, boolean deleted) {
    }

    private final SkillRepository skillRepository;
    private final NamespaceRepository namespaceRepository;
    private final NamespaceAccessService namespaceAccess;
    private final SkillHardDeleteService skillHardDeleteService;
    private final SearchIndexService searchIndexService;

    public SkillDeleteAppService(SkillOwnerAccessPolicy ownerAccess, SkillRepository skillRepository,
                                 NamespaceRepository namespaceRepository, NamespaceAccessService namespaceAccess,
                                 SkillHardDeleteService skillHardDeleteService,
                                 SearchIndexService searchIndexService) {
        this.ownerAccess = ownerAccess;
        this.skillRepository = skillRepository;
        this.namespaceRepository = namespaceRepository;
        this.namespaceAccess = namespaceAccess;
        this.skillHardDeleteService = skillHardDeleteService;
        this.searchIndexService = searchIndexService;
    }

    @Transactional
    public DeleteResult deleteSkill(String namespace,
                                    String slug,
                                    String targetOwnerId,
                                    PlatformPrincipal principal,
                                    AuditRequestContext auditRequestContext) {
        return deleteByCoordinate(namespace, slug, targetOwnerId, false, principal, auditRequestContext);
    }

    @Transactional
    public DeleteResult deleteSkillById(Long skillId,
                                        PlatformPrincipal principal,
                                        AuditRequestContext auditRequestContext) {
        Skill skill = skillRepository.findById(skillId)
                .orElseThrow(() -> new DomainNotFoundException("error.skill.notFound", skillId));
        Namespace namespace = namespaceRepository.findById(skill.getNamespaceId())
                .orElseThrow(() -> new DomainNotFoundException("error.namespace.notFound", skill.getNamespaceId()));
        return deleteExistingSkill(skill, namespace.getSlug(), skill.getSlug(), principal, true, auditRequestContext);
    }

    /** Upstream name for the portal delete-by-id entry; same checks as {@link #deleteSkillById}. */
    @Transactional
    public DeleteResult deleteSkillByIdFromPortal(Long skillId,
                                                  PlatformPrincipal principal,
                                                  AuditRequestContext auditRequestContext) {
        return deleteSkillById(skillId, principal, auditRequestContext);
    }

    @Transactional
    public DeleteResult deleteSkillFromPortal(String namespace,
                                              String slug,
                                              String targetOwnerId,
                                              PlatformPrincipal principal,
                                              AuditRequestContext auditRequestContext) {
        return deleteByCoordinate(namespace, slug, targetOwnerId, true, principal, auditRequestContext);
    }

    private DeleteResult deleteByCoordinate(String namespace,
                                            String slug,
                                            String targetOwnerId,
                                            boolean portal,
                                            PlatformPrincipal principal,
                                            AuditRequestContext auditRequestContext) {
        String normalizedNamespace = normalizeNamespace(namespace);
        List<Skill> candidates = skillRepository.findByNamespaceSlugAndSlug(normalizedNamespace, slug);
        String fallbackOwnerId = portal && principal != null ? principal.userId() : null;
        return resolveSkill(candidates, targetOwnerId, fallbackOwnerId)
                .map(skill -> deleteExistingSkill(skill, normalizedNamespace, slug, principal, portal, auditRequestContext))
                .orElseGet(() -> new DeleteResult(null, normalizedNamespace, slug, false));
    }

    private DeleteResult deleteExistingSkill(Skill skill,
                                             String namespace,
                                             String slug,
                                             PlatformPrincipal principal,
                                             boolean portal,
                                             AuditRequestContext auditRequestContext) {
        if (portal && principal != null && "api_token".equals(principal.oauthProvider())
                && !principal.platformRoles().contains("SUPER_ADMIN")) {
            // Upstream: an API token may delete a TEAM Skill only while its user is still a member.
            Namespace targetNamespace = namespaceRepository.findById(skill.getNamespaceId())
                    .orElseThrow(() -> new DomainNotFoundException("error.namespace.notFound", skill.getNamespaceId()));
            if (targetNamespace.getType() == NamespaceType.TEAM) {
                namespaceRepository.findLockedById(skill.getNamespaceId())
                        .orElseThrow(() -> new DomainForbiddenException("error.namespace.membership.required"));
                if (!namespaceAccess.isMember(skill.getNamespaceId(), principal.userId())) {
                    throw new DomainForbiddenException("error.namespace.membership.required");
                }
            }
        }
        if (!canDelete(skill, principal)) {
            throw new DomainForbiddenException("error.forbidden");
        }
        if (!portal || !principal.platformRoles().contains("SKILL_ADMIN")) {
            ownerAccess.assertCanWrite(skill, principal.userId(), principal.platformRoles());
        }
        searchIndexService.remove(skill.getId());
        skillHardDeleteService.hardDeleteSkill(
                skill,
                namespace,
                principal.userId(),
                auditRequestContext != null ? auditRequestContext.clientIp() : null,
                auditRequestContext != null ? auditRequestContext.userAgent() : null
        );
        return new DeleteResult(skill.getId(), namespace, slug, true);
    }

    private String normalizeNamespace(String namespace) {
        if (namespace == null) {
            return null;
        }
        return namespace.startsWith("@") ? namespace.substring(1) : namespace;
    }

    /**
     * Resolves a single skill from candidates sharing the same namespace+slug.
     * If targetOwnerId is provided, matches exactly by owner.
     * When multiple candidates exist and no ownerId is specified, returns empty
     * to force callers to provide an explicit owner for accurate targeting.
     */
    private Optional<Skill> resolveSkill(List<Skill> candidates, String targetOwnerId, String fallbackOwnerId) {
        if (candidates.isEmpty()) {
            return Optional.empty();
        }
        if (targetOwnerId != null && !targetOwnerId.isBlank()) {
            return candidates.stream()
                    .filter(s -> targetOwnerId.equals(s.getOwnerId()))
                    .findFirst();
        }
        if (candidates.size() == 1) {
            return Optional.of(candidates.get(0));
        }
        if (fallbackOwnerId != null && !fallbackOwnerId.isBlank()) {
            return candidates.stream()
                    .filter(s -> fallbackOwnerId.equals(s.getOwnerId()))
                    .findFirst();
        }
        // Multiple candidates without explicit owner — require ownerId
        return Optional.empty();
    }

    private boolean canDelete(Skill skill, PlatformPrincipal principal) {
        if (principal == null) {
            return false;
        }
        // Upstream handover: the recorded responsible maintainer may delete like the owner.
        return principal.platformRoles().contains("SUPER_ADMIN")
                || principal.userId().equals(skill.getOwnerId())
                || ownerAccess.isResponsible(skill, principal.userId());
    }
}
