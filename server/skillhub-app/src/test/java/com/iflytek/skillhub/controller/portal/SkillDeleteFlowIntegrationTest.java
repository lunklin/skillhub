package com.iflytek.skillhub.controller.portal;

import com.iflytek.skillhub.TestRedisConfig;
import com.iflytek.skillhub.auth.device.DeviceAuthService;
import com.iflytek.skillhub.auth.rbac.PlatformPrincipal;
import com.iflytek.skillhub.domain.namespace.Namespace;
import com.iflytek.skillhub.domain.namespace.NamespaceMember;
import com.iflytek.skillhub.domain.namespace.NamespaceMemberRepository;
import com.iflytek.skillhub.domain.namespace.NamespaceRole;
import com.iflytek.skillhub.domain.namespace.NamespaceRepository;
import com.iflytek.skillhub.domain.skill.Skill;
import com.iflytek.skillhub.domain.skill.SkillFile;
import com.iflytek.skillhub.domain.skill.SkillFileRepository;
import com.iflytek.skillhub.domain.skill.SkillRepository;
import com.iflytek.skillhub.domain.skill.SkillVersion;
import com.iflytek.skillhub.domain.skill.SkillVersionRepository;
import com.iflytek.skillhub.domain.skill.SkillVisibility;
import com.iflytek.skillhub.domain.user.UserAccount;
import com.iflytek.skillhub.domain.user.UserAccountRepository;
import com.iflytek.skillhub.search.SearchIndexService;
import com.iflytek.skillhub.support.PostgresTestImage;
import com.iflytek.skillhub.storage.ObjectStorageService;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestRedisConfig.class)
@Testcontainers
class SkillDeleteFlowIntegrationTest {

    // CLI deletion takes a PostgreSQL row lock before checking TEAM membership.
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(PostgresTestImage.name());

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        registry.add("spring.flyway.enabled", () -> true);
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
    }

    @Autowired
    private UserAccountRepository users;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private NamespaceRepository namespaceRepository;

    @Autowired
    private SkillRepository skillRepository;

    @Autowired
    private SkillVersionRepository skillVersionRepository;

    @Autowired
    private SkillFileRepository skillFileRepository;

    @MockitoBean
    private SearchIndexService searchIndexService;

    @MockitoBean
    private ObjectStorageService objectStorageService;

    @Autowired
    private NamespaceMemberRepository namespaceMemberRepository;

    @MockitoBean
    private DeviceAuthService deviceAuthService;

    @Test
    void portalDeleteById_removesPersistedSkillGraphForOwner() throws Exception {
        PersistedSkillGraph graph = createSkillGraph("owner-1");

        mockMvc.perform(delete("/api/web/skills/id/" + graph.skill().getId())
                        .with(authentication(portalAuth("owner-1", "USER")))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.skillId").value(graph.skill().getId()))
                .andExpect(jsonPath("$.data.namespace").value(graph.namespace().getSlug()))
                .andExpect(jsonPath("$.data.slug").value(graph.skill().getSlug()))
                .andExpect(jsonPath("$.data.deleted").value(true));

        assertThat(skillRepository.findById(graph.skill().getId())).isEmpty();
        assertThat(skillVersionRepository.findBySkillId(graph.skill().getId())).isEmpty();
        assertThat(skillFileRepository.findByVersionId(graph.version().getId())).isEmpty();
        verify(searchIndexService).remove(graph.skill().getId());
        verify(objectStorageService).deleteObjects(argThat(keys ->
                keys.contains(graph.file().getStorageKey())
                        && keys.contains("packages/" + graph.skill().getId() + "/" + graph.version().getId() + "/bundle.zip")));
    }

    @Test
    void portalDeleteById_rejectsNonOwnerAndKeepsPersistedSkillGraph() throws Exception {
        PersistedSkillGraph graph = createSkillGraph("owner-1");

        mockMvc.perform(delete("/api/web/skills/id/" + graph.skill().getId())
                        .with(authentication(portalAuth("user-2", "USER")))
                        .with(csrf()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));

        assertThat(skillRepository.findById(graph.skill().getId())).isPresent();
        assertThat(skillVersionRepository.findBySkillId(graph.skill().getId())).hasSize(1);
        assertThat(skillFileRepository.findByVersionId(graph.version().getId())).hasSize(1);
        verify(searchIndexService, never()).remove(graph.skill().getId());
        verify(objectStorageService, never()).deleteObjects(org.mockito.ArgumentMatchers.anyList());
    }

    @Test
    void cliDelete_rejectsNonOwnerAndKeepsPersistedSkillGraph() throws Exception {
        PersistedSkillGraph graph = createSkillGraph("owner-1");

        mockMvc.perform(delete("/api/cli/v1/skills/{namespace}/{slug}",
                        graph.namespace().getSlug(), graph.skill().getSlug())
                        .with(authentication(apiAuth("user-2", "USER")))
                        .with(csrf()))
                .andExpect(status().isForbidden());

        assertThat(skillRepository.findById(graph.skill().getId())).isPresent();
        assertThat(skillVersionRepository.findBySkillId(graph.skill().getId())).hasSize(1);
        assertThat(skillFileRepository.findByVersionId(graph.version().getId())).hasSize(1);
        verify(searchIndexService, never()).remove(graph.skill().getId());
        verify(objectStorageService, never()).deleteObjects(org.mockito.ArgumentMatchers.anyList());
    }

    @Test
    void cliDelete_requiresTeamMembershipForSkillAdminOwner() throws Exception {
        PersistedSkillGraph graph = createSkillGraph("skill-admin", false);

        mockMvc.perform(delete("/api/cli/v1/skills/{namespace}/{slug}",
                        graph.namespace().getSlug(), graph.skill().getSlug())
                        .with(authentication(apiAuth("skill-admin", "SKILL_ADMIN")))
                        .with(csrf()))
                .andExpect(status().isForbidden());

        assertThat(skillRepository.findById(graph.skill().getId())).isPresent();
        verify(searchIndexService, never()).remove(graph.skill().getId());

        mockMvc.perform(delete("/api/web/skills/id/" + graph.skill().getId())
                        .with(authentication(portalAuth("skill-admin", "SKILL_ADMIN")))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.deleted").value(true));

        assertThat(skillRepository.findById(graph.skill().getId())).isEmpty();
    }

    @Test
    void coordinateDelete_preservesSoleMatchWhenExplicitOwnerDiffers() throws Exception {
        PersistedSkillGraph graph = createSkillGraph("owner-1");

        mockMvc.perform(delete("/api/v1/skills/{namespace}/{slug}", graph.namespace().getSlug(), graph.skill().getSlug())
                        .param("ownerId", "previous-owner")
                        .with(authentication(apiAuth("super-1", "SUPER_ADMIN")))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.deleted").value(false));

        assertThat(skillRepository.findById(graph.skill().getId())).isPresent();
        assertThat(skillVersionRepository.findBySkillId(graph.skill().getId())).hasSize(1);
        assertThat(skillFileRepository.findByVersionId(graph.version().getId())).hasSize(1);
        verify(searchIndexService, never()).remove(graph.skill().getId());
        verify(objectStorageService, never()).deleteObjects(org.mockito.ArgumentMatchers.anyList());
    }

    @Test
    void adminDeleteById_removesPersistedSkillGraphForSuperAdmin() throws Exception {
        PersistedSkillGraph graph = createSkillGraph("owner-1");

        mockMvc.perform(delete("/api/v1/skills/id/" + graph.skill().getId())
                        .with(authentication(apiAuth("super-1", "SUPER_ADMIN")))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.skillId").value(graph.skill().getId()))
                .andExpect(jsonPath("$.data.namespace").value(graph.namespace().getSlug()))
                .andExpect(jsonPath("$.data.slug").value(graph.skill().getSlug()))
                .andExpect(jsonPath("$.data.deleted").value(true));

        assertThat(skillRepository.findById(graph.skill().getId())).isEmpty();
        assertThat(skillVersionRepository.findBySkillId(graph.skill().getId())).isEmpty();
        assertThat(skillFileRepository.findByVersionId(graph.version().getId())).isEmpty();
        verify(searchIndexService).remove(graph.skill().getId());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void adminDelete_preservesSuperAdminAuthorityAfterLeavingOwnedTeam(boolean byId) throws Exception {
        PersistedSkillGraph graph = createSkillGraph("super-1", false);
        String path = byId
                ? "/api/v1/skills/id/" + graph.skill().getId()
                : "/api/v1/skills/" + graph.namespace().getSlug() + "/" + graph.skill().getSlug();

        mockMvc.perform(delete(path)
                        .with(authentication(apiAuth("super-1", "SUPER_ADMIN")))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.deleted").value(true));

        assertThat(skillRepository.findById(graph.skill().getId())).isEmpty();
        assertThat(skillVersionRepository.findBySkillId(graph.skill().getId())).isEmpty();
        assertThat(skillFileRepository.findByVersionId(graph.version().getId())).isEmpty();
        verify(searchIndexService).remove(graph.skill().getId());
    }

    private PersistedSkillGraph createSkillGraph(String ownerId) {
        return createSkillGraph(ownerId, true);
    }

    private PersistedSkillGraph createSkillGraph(String ownerId, boolean ownerIsMember) {
        for (String id : Set.of("system", "owner-1", "user-2", "super-1", "skill-admin")) {
            users.findById(id).orElseGet(() -> users.save(new UserAccount(id, id, null, null)));
        }
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        Namespace namespace = namespaceRepository.save(new Namespace("global-delete-" + suffix, "Global Delete " + suffix, "system"));
        if (ownerIsMember) {
            namespaceMemberRepository.save(new NamespaceMember(namespace.getId(), ownerId, NamespaceRole.MEMBER));
        }

        Skill skill = new Skill(namespace.getId(), "demo-skill-" + suffix, ownerId, SkillVisibility.PUBLIC);
        skill.setCreatedBy(ownerId);
        skill.setUpdatedBy(ownerId);
        skill = skillRepository.save(skill);
        skillRepository.flush();

        SkillVersion version = new SkillVersion(skill.getId(), "1.0.0", ownerId);
        version = skillVersionRepository.save(version);
        skillVersionRepository.flush();

        skill.setLatestVersionId(version.getId());
        skill.setUpdatedBy(ownerId);
        skill = skillRepository.save(skill);
        skillRepository.flush();

        SkillFile file = skillFileRepository.save(new SkillFile(
                version.getId(),
                "SKILL.md",
                12L,
                "text/markdown",
                "sha-" + suffix,
                "skills/" + skill.getId() + "/" + version.getId() + "/SKILL.md"
        ));

        return new PersistedSkillGraph(namespace, skill, version, file);
    }

    private UsernamePasswordAuthenticationToken portalAuth(String userId, String... roles) {
        PlatformPrincipal principal = new PlatformPrincipal(
                userId,
                userId,
                userId + "@example.com",
                "",
                "session",
                Set.of(roles)
        );
        List<SimpleGrantedAuthority> authorities = java.util.Arrays.stream(roles)
                .map(role -> new SimpleGrantedAuthority("ROLE_" + role))
                .toList();
        return new UsernamePasswordAuthenticationToken(principal, null, authorities);
    }

    private UsernamePasswordAuthenticationToken apiAuth(String userId, String... roles) {
        PlatformPrincipal principal = new PlatformPrincipal(
                userId,
                userId,
                userId + "@example.com",
                "",
                "api_token",
                Set.of(roles)
        );
        List<SimpleGrantedAuthority> authorities = new java.util.ArrayList<>();
        for (String role : roles) {
            authorities.add(new SimpleGrantedAuthority("ROLE_" + role));
        }
        authorities.add(new SimpleGrantedAuthority("SCOPE_skill:delete"));
        return new UsernamePasswordAuthenticationToken(principal, null, authorities);
    }

    private record PersistedSkillGraph(Namespace namespace, Skill skill, SkillVersion version, SkillFile file) {
    }
}
