package com.iflytek.skillhub.controller.portal;

import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.iflytek.skillhub.domain.skill.validation.PackageEntry;
import org.mockito.ArgumentMatchers;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.iflytek.skillhub.TestRedisConfig;
import com.iflytek.skillhub.auth.device.DeviceAuthService;
import com.iflytek.skillhub.auth.rbac.PlatformPrincipal;
import com.iflytek.skillhub.auth.token.ApiTokenAuthenticationFilter;
import com.iflytek.skillhub.domain.namespace.NamespaceMemberRepository;
import com.iflytek.skillhub.domain.skill.Skill;
import com.iflytek.skillhub.domain.skill.SkillVersion;
import com.iflytek.skillhub.domain.skill.service.SkillSelectionRequiredException;
import com.iflytek.skillhub.domain.skill.SkillVersionStatus;
import com.iflytek.skillhub.domain.skill.SkillVisibility;
import com.iflytek.skillhub.domain.skill.service.SkillPublishService;
import com.iflytek.skillhub.domain.skill.service.ManagedSkillSubmission;
import com.iflytek.skillhub.metrics.SkillHubMetrics;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestRedisConfig.class)
class SkillPublishControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private SkillPublishService skillPublishService;

    @MockitoBean
    private ManagedSkillSubmission managedSubmission;

    @MockitoBean
    private NamespaceMemberRepository namespaceMemberRepository;

    @MockitoBean
    private DeviceAuthService deviceAuthService;

    @MockitoBean
    private SkillHubMetrics skillHubMetrics;

    private MockMultipartHttpServletRequestBuilder managedPublish() throws Exception {
        String path = "/api/web/skills/managed/publish";
        given(managedSubmission.protectsNamespace("managed")).willReturn(true);
        given(managedSubmission.allowsRoute(path, 27L)).willReturn(true);
        var principal = new PlatformPrincipal("author", "author", null, null, "api_token",
                Set.of("USER"), Set.of("skill:submit"));
        var auth = new UsernamePasswordAuthenticationToken(principal, null,
                List.of(new SimpleGrantedAuthority("ROLE_USER"), new SimpleGrantedAuthority("SCOPE_skill:submit")));
        return multipart(path)
                .file(new MockMultipartFile("file", "skill.zip", "application/zip", buildZipBytes()))
                .param("visibility", "NAMESPACE_ONLY")
                .requestAttr(ApiTokenAuthenticationFilter.AUTHENTICATED_TOKEN_ID, 27L)
                .with(authentication(auth)).with(csrf());
    }

    @ParameterizedTest
    @CsvSource({"changelog,Release notes", "skillId,202"})
    void managedPublishRejectsUnsupportedParameters(String parameter, String value) throws Exception {
        mockMvc.perform(managedPublish().param(parameter, value))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
        verifyNoInteractions(skillPublishService);
    }

    @Test
    void managedPublishAcceptsBlankReleaseNotes() throws Exception {
        var version = new SkillVersion(12L, "1.0.0", "author");
        version.setStatus(SkillVersionStatus.PENDING_REVIEW);
        given(skillPublishService.publishManagedSubmission(eq("managed"), anyList(), eq("author"),
                eq(SkillVisibility.NAMESPACE_ONLY), eq(Set.of("USER")), eq(false),
                eq(Set.of("skill:submit")), eq(27L)))
                .willReturn(new SkillPublishService.PublishResult(12L, "demo-skill", version));
        mockMvc.perform(managedPublish().param("changelog", "  "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.skillId").value(12));
    }

    @Test
    void publish_recordsMetricsAfterSuccess() throws Exception {
        SkillVersion version = new SkillVersion(12L, "1.0.0", "usr_1");
        version.setStatus(SkillVersionStatus.PENDING_REVIEW);
        version.setFileCount(1);
        version.setTotalSize(128L);
        ReflectionTestUtils.setField(version, "id", 34L);

        given(skillPublishService.publishFromEntries(
            eq("global"),
            ArgumentMatchers.<List<PackageEntry>>any(),
            eq("usr_1"),
            eq(SkillVisibility.PUBLIC),
            eq(Set.of("SUPER_ADMIN")),
            eq(false)))
            .willReturn(new SkillPublishService.PublishResult(12L, "demo-skill", version));

        PlatformPrincipal principal = new PlatformPrincipal(
            "usr_1",
            "publisher",
            "publisher@example.com",
            "",
            "local",
            Set.of("SUPER_ADMIN")
        );
        var auth = new UsernamePasswordAuthenticationToken(
            principal,
            null,
            List.of(new SimpleGrantedAuthority("ROLE_SUPER_ADMIN"))
        );

        MockMultipartFile file = new MockMultipartFile(
            "file",
            "skill.zip",
            "application/zip",
            buildZipBytes()
        );

        mockMvc.perform(multipart("/api/v1/skills/global/publish")
                .file(file)
                .param("visibility", "PUBLIC")
                .with(authentication(auth))
                .with(csrf()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(0))
            .andExpect(jsonPath("$.data.skillId").value(12))
            .andExpect(jsonPath("$.data.slug").value("demo-skill"));

        verify(skillHubMetrics).incrementSkillPublish("global", "PENDING_REVIEW");
    }

    @Test
    void publish_passesWarningConfirmationFlag() throws Exception {
        SkillVersion version = new SkillVersion(12L, "1.0.0", "usr_1");
        version.setStatus(SkillVersionStatus.PENDING_REVIEW);
        version.setFileCount(1);
        version.setTotalSize(128L);
        ReflectionTestUtils.setField(version, "id", 34L);

        given(skillPublishService.publishFromEntries(
            eq("global"),
            ArgumentMatchers.<List<PackageEntry>>any(),
            eq("usr_1"),
            eq(SkillVisibility.PUBLIC),
            eq(Set.of("SUPER_ADMIN")),
            eq(true)))
            .willReturn(new SkillPublishService.PublishResult(12L, "demo-skill", version));

        PlatformPrincipal principal = new PlatformPrincipal(
            "usr_1",
            "publisher",
            "publisher@example.com",
            "",
            "local",
            Set.of("SUPER_ADMIN")
        );
        var auth = new UsernamePasswordAuthenticationToken(
            principal,
            null,
            List.of(new SimpleGrantedAuthority("ROLE_SUPER_ADMIN"))
        );

        MockMultipartFile file = new MockMultipartFile(
            "file",
            "skill.zip",
            "application/zip",
            buildZipBytes()
        );

        mockMvc.perform(multipart("/api/v1/skills/global/publish")
                .file(file)
                .param("visibility", "PUBLIC")
                .param("confirmWarnings", "true")
                .with(authentication(auth))
                .with(csrf()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(0));
    }

    @Test
    void publish_nestedSkillMdReturnsWarningForIgnoredFiles() throws Exception {
        PlatformPrincipal principal = new PlatformPrincipal(
            "usr_1", "publisher", "publisher@example.com", "", "local", Set.of("SUPER_ADMIN"));
        var auth = new UsernamePasswordAuthenticationToken(
            principal, null, List.of(new SimpleGrantedAuthority("ROLE_SUPER_ADMIN")));

        MockMultipartFile file = new MockMultipartFile(
            "file", "skill.zip", "application/zip",
            buildZipWithNestedSkillMd());

        mockMvc.perform(multipart("/api/v1/skills/global/publish")
                .file(file)
                .param("visibility", "PUBLIC")
                .with(authentication(auth))
                .with(csrf()))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.msg").value(
                org.hamcrest.Matchers.containsString("stray.txt")));

        verify(skillPublishService, never()).publishFromEntries(
            eq("global"), anyList(), eq("usr_1"),
            eq(SkillVisibility.PUBLIC), eq(Set.of("SUPER_ADMIN")), eq(false));
    }

    @Test
    void publish_nestedSkillMdSucceedsWithConfirmWarnings() throws Exception {
        SkillVersion version = new SkillVersion(12L, "1.0.0", "usr_1");
        version.setStatus(SkillVersionStatus.PENDING_REVIEW);
        version.setFileCount(1);
        version.setTotalSize(128L);
        ReflectionTestUtils.setField(version, "id", 34L);

        given(skillPublishService.publishFromEntries(
            eq("global"), ArgumentMatchers.<List<PackageEntry>>any(),
            eq("usr_1"), eq(SkillVisibility.PUBLIC),
            eq(Set.of("SUPER_ADMIN")), eq(true)))
            .willReturn(new SkillPublishService.PublishResult(12L, "demo-skill", version));

        PlatformPrincipal principal = new PlatformPrincipal(
            "usr_1", "publisher", "publisher@example.com", "", "local", Set.of("SUPER_ADMIN"));
        var auth = new UsernamePasswordAuthenticationToken(
            principal, null, List.of(new SimpleGrantedAuthority("ROLE_SUPER_ADMIN")));

        MockMultipartFile file = new MockMultipartFile(
            "file", "skill.zip", "application/zip",
            buildZipWithNestedSkillMd());

        mockMvc.perform(multipart("/api/v1/skills/global/publish")
                .file(file)
                .param("visibility", "PUBLIC")
                .param("confirmWarnings", "true")
                .with(authentication(auth))
                .with(csrf()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(0));
    }

    @Test
    void publishPassesExplicitDisplayNameWithoutRewritingPackage() throws Exception {
        SkillVersion version = new SkillVersion(12L, "1.0.0", "usr_1");
        version.setStatus(SkillVersionStatus.PENDING_REVIEW);
        given(skillPublishService.publishFromEntries(eq("global"), ArgumentMatchers.<List<PackageEntry>>any(),
                eq("usr_1"), eq(SkillVisibility.PUBLIC), eq(Set.of("SUPER_ADMIN")), eq(false), eq(" 网页标题 ")))
                .willReturn(new SkillPublishService.PublishResult(12L, "demo-skill", version));
        var principal = new PlatformPrincipal("usr_1", "publisher", "publisher@example.com", "", "local", Set.of("SUPER_ADMIN"));
        var auth = new UsernamePasswordAuthenticationToken(principal, null, List.of(new SimpleGrantedAuthority("ROLE_SUPER_ADMIN")));
        mockMvc.perform(multipart("/api/v1/skills/global/publish")
                .file(new MockMultipartFile("file", "skill.zip", "application/zip", buildZipBytes()))
                .param("visibility", "PUBLIC").param("displayName", " 网页标题 ")
                .with(authentication(auth)).with(csrf()))
                .andExpect(status().isOk());
    }

    @Test
    void publishSelectionRequiredReturnsTheCandidatesAsData() throws Exception {
        Skill maintained = Skill.namespaceOwned(1L, "demo-skill", SkillVisibility.NAMESPACE_ONLY);
        ReflectionTestUtils.setField(maintained, "id", 202L);
        maintained.setDisplayName("Demo Skill");
        given(skillPublishService.publishFromEntries(eq("global"), ArgumentMatchers.<List<PackageEntry>>any(),
                eq("usr_1"), eq(SkillVisibility.NAMESPACE_ONLY), eq(Set.of()), eq(false)))
                .willThrow(new SkillSelectionRequiredException("demo-skill", List.of(maintained)));
        var principal = new PlatformPrincipal("usr_1", "publisher", "publisher@example.com", "", "local", Set.of());
        var auth = new UsernamePasswordAuthenticationToken(principal, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));

        mockMvc.perform(multipart("/api/web/skills/global/publish")
                .file(new MockMultipartFile("file", "skill.zip", "application/zip", buildZipBytes()))
                .param("visibility", "NAMESPACE_ONLY")
                .with(authentication(auth)).with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(409))
                .andExpect(jsonPath("$.errorCode").value("error.skill.selectionRequired"))
                .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("202")))
                .andExpect(jsonPath("$.data.slug").value("demo-skill"))
                .andExpect(jsonPath("$.data.candidates.length()").value(1))
                .andExpect(jsonPath("$.data.candidates[0].skillId").value(202))
                .andExpect(jsonPath("$.data.candidates[0].displayName").value("Demo Skill"))
                .andExpect(jsonPath("$.data.candidates[0].visibility").value("NAMESPACE_ONLY"));
    }

    @Test
    void publishPassesTheSelectedRecordOn() throws Exception {
        SkillVersion version = new SkillVersion(202L, "2.0.0", "usr_1");
        version.setStatus(SkillVersionStatus.PENDING_REVIEW);
        given(skillPublishService.publishFromEntries(eq("global"), ArgumentMatchers.<List<PackageEntry>>any(),
                eq("usr_1"), eq(SkillVisibility.NAMESPACE_ONLY), eq(Set.of()), eq(false),
                ArgumentMatchers.isNull(), ArgumentMatchers.isNull(), ArgumentMatchers.isNull(), eq(false), eq(202L)))
                .willReturn(new SkillPublishService.PublishResult(202L, "demo-skill", version));
        var principal = new PlatformPrincipal("usr_1", "publisher", "publisher@example.com", "", "local", Set.of());
        var auth = new UsernamePasswordAuthenticationToken(principal, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));

        mockMvc.perform(multipart("/api/web/skills/global/publish")
                .file(new MockMultipartFile("file", "skill.zip", "application/zip", buildZipBytes()))
                .param("visibility", "NAMESPACE_ONLY").param("skillId", "202")
                .with(authentication(auth)).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.skillId").value(202));
    }

    @Test
    void packagePreviewReturnsDefaultsWithoutPublishing() throws Exception {
        byte[] archive;
        try (var output = new ByteArrayOutputStream(); var zip = new ZipOutputStream(output)) {
            zip.putNextEntry(new ZipEntry("SKILL.md"));
            zip.write("---\nname: example-skill\ndescription: Package summary\nversion: 1.0.0\nmetadata:\n  display-name: 包内标题\n---\nBody".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.finish();
            archive = output.toByteArray();
        }
        var principal = new PlatformPrincipal("usr_1", "publisher", "publisher@example.com", "", "local", Set.of());
        var auth = new UsernamePasswordAuthenticationToken(principal, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
        for (String base : List.of("/api/v1", "/api/web")) {
            mockMvc.perform(multipart(base + "/skills/package-preview")
                    .file(new MockMultipartFile("file", "skill.zip", "application/zip", archive))
                    .with(authentication(auth)).with(csrf()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.name").value("example-skill"))
                    .andExpect(jsonPath("$.data.displayName").value("包内标题"))
                    .andExpect(jsonPath("$.data.description").value("Package summary"))
                    .andExpect(jsonPath("$.data.version").value("1.0.0"));
        }
        org.mockito.Mockito.verifyNoInteractions(skillPublishService);
    }

    @Test
    void packagePreviewNormalizesNestedSkillAlongsideRootReadmeLikePublish() throws Exception {
        byte[] archive;
        try (var output = new ByteArrayOutputStream(); var zip = new ZipOutputStream(output)) {
            zip.putNextEntry(new ZipEntry("README.md"));
            zip.write("Repository overview".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("foo/SKILL.md"));
            zip.write("---\nname: foo\ndescription: Nested skill\nversion: 1.0.0\nmetadata:\n  display-name: 嵌套技能\n---\nBody".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.finish();
            archive = output.toByteArray();
        }
        var principal = new PlatformPrincipal("preview_nested", "publisher", "publisher@example.com", "", "local", Set.of());
        var auth = new UsernamePasswordAuthenticationToken(principal, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
        for (String base : List.of("/api/v1", "/api/web")) {
            mockMvc.perform(multipart(base + "/skills/package-preview")
                    .file(new MockMultipartFile("file", "skill.zip", "application/zip", archive))
                    .with(authentication(auth)).with(csrf()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.name").value("foo"))
                    .andExpect(jsonPath("$.data.displayName").value("嵌套技能"))
                    .andExpect(jsonPath("$.data.description").value("Nested skill"));
        }
        org.mockito.Mockito.verifyNoInteractions(skillPublishService);
    }

    @Test
    void packagePreviewRejectsAnonymousWithoutPublishing() throws Exception {
        mockMvc.perform(multipart("/api/v1/skills/package-preview")
                .file(new MockMultipartFile("file", "skill.zip", "application/zip", buildZipBytes()))
                .with(csrf()))
                .andExpect(status().isUnauthorized());
        org.mockito.Mockito.verifyNoInteractions(skillPublishService);
    }

    private byte[] buildZipBytes() throws Exception {
        try (ByteArrayOutputStream output = new ByteArrayOutputStream();
             ZipOutputStream zip = new ZipOutputStream(output, StandardCharsets.UTF_8)) {
            zip.putNextEntry(new ZipEntry("SKILL.md"));
            zip.write("""
                ---
                name: Demo Skill
                version: 1.0.0
                ---
                """.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.finish();
            return output.toByteArray();
        }
    }

    private byte[] buildZipWithNestedSkillMd() throws Exception {
        try (ByteArrayOutputStream output = new ByteArrayOutputStream();
             ZipOutputStream zip = new ZipOutputStream(output, StandardCharsets.UTF_8)) {
            zip.putNextEntry(new ZipEntry("my-skill/SKILL.md"));
            zip.write("""
                ---
                name: Demo Skill
                version: 1.0.0
                ---
                """.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("stray.txt"));
            zip.write("ignored file".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.finish();
            return output.toByteArray();
        }
    }
}
