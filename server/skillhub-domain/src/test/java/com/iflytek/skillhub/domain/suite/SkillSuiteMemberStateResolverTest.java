package com.iflytek.skillhub.domain.suite;

import com.iflytek.skillhub.domain.namespace.Namespace;
import com.iflytek.skillhub.domain.namespace.NamespaceRepository;
import com.iflytek.skillhub.domain.namespace.NamespaceRole;
import com.iflytek.skillhub.domain.namespace.NamespaceStatus;
import com.iflytek.skillhub.domain.skill.Skill;
import com.iflytek.skillhub.domain.skill.SkillRepository;
import com.iflytek.skillhub.domain.skill.SkillVersion;
import com.iflytek.skillhub.domain.skill.SkillVersionRepository;
import com.iflytek.skillhub.domain.skill.SkillVersionStatus;
import com.iflytek.skillhub.domain.skill.SkillVisibility;
import com.iflytek.skillhub.domain.skill.VisibilityChecker;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SkillSuiteMemberStateResolverTest {

    @Test
    void appliesCanonicalSkillVisibilityRulesToMemberBrowsing() {
        SkillRepository skillRepository = mock(SkillRepository.class);
        SkillVersionRepository versionRepository = mock(SkillVersionRepository.class);
        NamespaceRepository namespaceRepository = mock(NamespaceRepository.class);
        SkillSuiteMemberStateResolver resolver = new SkillSuiteMemberStateResolver(
                skillRepository, versionRepository, namespaceRepository, new VisibilityChecker(skill -> true));

        Namespace namespace = new Namespace("team", "Team", "owner");
        Skill skill = new Skill(1L, "private-helper", "skill-owner", SkillVisibility.PRIVATE);
        skill.setDisplayName("Private Helper");
        skill.setSummary("Private metadata");
        skill.setLatestVersionId(40L);
        SkillVersion version = new SkillVersion(30L, "1.0.0", "skill-owner");
        version.setStatus(SkillVersionStatus.PUBLISHED);
        version.setDownloadReady(true);
        setId(namespace, 1L);
        setId(skill, 30L);
        setId(version, 40L);

        SkillSuiteVersionMember member = new SkillSuiteVersionMember(
                20L,
                new SkillSuiteMemberSelection(
                        30L, 40L, "team", "private-helper", "1.0.0", "sha256:private"),
                0,
                true);
        when(versionRepository.findByIdIn(List.of(40L))).thenReturn(List.of(version));
        when(skillRepository.findByIdIn(List.of(30L))).thenReturn(List.of(skill));
        when(namespaceRepository.findByIdIn(List.of(1L))).thenReturn(List.of(namespace));

        SkillSuiteMemberState ordinaryMember = resolver.resolveForViewer(
                List.of(member), "suite-author", Map.of(1L, NamespaceRole.MEMBER), Set.of()).getFirst();
        SkillSuiteMemberState skillOwner = resolver.resolveForViewer(
                List.of(member), "skill-owner", Map.of(1L, NamespaceRole.MEMBER), Set.of()).getFirst();

        assertThat(ordinaryMember.viewerCanRead()).isFalse();
        assertThat(skillOwner.viewerCanRead()).isTrue();
    }

    @Test
    void archivedMemberNamespaceBlocksBrowsingForOutsidersButAllowsItsMembers() {
        SkillRepository skillRepository = mock(SkillRepository.class);
        SkillVersionRepository versionRepository = mock(SkillVersionRepository.class);
        NamespaceRepository namespaceRepository = mock(NamespaceRepository.class);
        var resolver = new SkillSuiteMemberStateResolver(
                skillRepository, versionRepository, namespaceRepository, new VisibilityChecker(skill -> true));

        Namespace memberNamespace = new Namespace("other", "Other team", "owner");
        setId(memberNamespace, 2L);
        Skill skill = new Skill(2L, "public-helper", "skill-owner", SkillVisibility.PUBLIC);
        setId(skill, 30L);
        skill.setLatestVersionId(40L);
        SkillVersion version = new SkillVersion(30L, "1.0.0", "skill-owner");
        setId(version, 40L);
        version.setStatus(SkillVersionStatus.PUBLISHED);
        version.setDownloadReady(true);
        var member = new SkillSuiteVersionMember(20L,
                new SkillSuiteMemberSelection(30L, 40L, "other", "public-helper", "1.0.0", "sha256:public"),
                0, true);
        when(versionRepository.findByIdIn(List.of(40L))).thenReturn(List.of(version));
        when(skillRepository.findByIdIn(List.of(30L))).thenReturn(List.of(skill));
        when(namespaceRepository.findByIdIn(List.of(2L))).thenReturn(List.of(memberNamespace));

        assertThat(resolver.resolveForViewer(List.of(member), null, Map.of(), Set.of())
                .getFirst().viewerCanRead()).isTrue();

        memberNamespace.setStatus(NamespaceStatus.ARCHIVED);
        assertThat(resolver.resolveForViewer(List.of(member), null, Map.of(), Set.of())
                .getFirst().viewerCanRead()).isFalse();
        assertThat(resolver.resolveForViewer(List.of(member), "suite-member", Map.of(1L, NamespaceRole.MEMBER), Set.of())
                .getFirst().viewerCanRead()).isFalse();
        assertThat(resolver.resolveForViewer(List.of(member), "other-member", Map.of(2L, NamespaceRole.MEMBER), Set.of())
                .getFirst().viewerCanRead()).isTrue();
    }

    private void setId(Object target, Long id) {
        try {
            var field = target.getClass().getDeclaredField("id");
            field.setAccessible(true);
            field.set(target, id);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }
}
