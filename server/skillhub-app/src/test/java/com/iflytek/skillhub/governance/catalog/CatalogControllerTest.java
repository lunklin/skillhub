package com.iflytek.skillhub.governance.catalog;

import static com.iflytek.skillhub.domain.governance.CatalogAsset.*;
import static com.iflytek.skillhub.governance.catalog.CatalogDtos.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.iflytek.skillhub.auth.rbac.PlatformPrincipal;
import com.iflytek.skillhub.dto.ApiResponseFactory;
import com.iflytek.skillhub.observability.RequestIdAccessor;
import java.time.Clock;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class CatalogControllerTest {
    private static final String ROOT = "/api/v1/governance/assets";
    private final CatalogService catalog = mock(CatalogService.class);
    private final PlatformPrincipal actor = new PlatformPrincipal("demo-actor", "Demo", null, null, "local", Set.of("USER"));
    private final RequestIdAccessor requestId = new RequestIdAccessor();
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        mvc = MockMvcBuilders.standaloneSetup(new CatalogController(catalog,
                        new ApiResponseFactory(new StaticMessageSource(), Clock.systemUTC(), requestId)))
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver()).build();
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(actor, null, List.of()));
    }

    @AfterEach
    void clearAuth() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void bindsFilterAndPagingToTrustedActor() throws Exception {
        when(catalog.list(actor, new Filters("demo", Type.skill, "team", null, null, State.ungoverned, null), 1, 10))
                .thenReturn(new Page<>(List.of(), 0, 1, 10));
        try (var scope = requestId.open("catalog-test")) {
            mvc.perform(get(ROOT).param("q", "demo").param("assetType", "skill").param("namespace", "team")
                            .param("state", "ungoverned").param("page", "1").param("size", "10"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(0))
                    .andExpect(jsonPath("$.requestId").value("catalog-test"))
                    .andExpect(jsonPath("$.data.items").isArray())
                    .andExpect(jsonPath("$.data.page").value(1))
                    .andExpect(jsonPath("$.data.size").value(10));
        }
        verify(catalog).list(actor, new Filters("demo", Type.skill, "team", null, null, State.ungoverned, null), 1, 10);
    }

    @Test
    void rejectsSummaryPaginationUnexpectedRegistryAndMalformedBodies() throws Exception {
        mvc.perform(get(ROOT + "/summary").param("page", "0")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_INPUT"));
        mvc.perform(get(ROOT).param("registryId", "untrusted")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_INPUT"));
        mvc.perform(get(ROOT).param("size", "101")).andExpect(status().isBadRequest());
        mvc.perform(get(ROOT).param("namespace", "one", "two")).andExpect(status().isBadRequest());
        mvc.perform(post(ROOT).contentType(MediaType.APPLICATION_JSON).content("""
                {"assetType":"agent","ownerId":"spoofed","version":{"resolvedVersion":"v1"}}
                """)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("INVALID_INPUT"));
        mvc.perform(post(ROOT).contentType(MediaType.APPLICATION_JSON).content("""
                {"assetType":"agent","version":{"resolvedVersion":"v1","unknown":"spoofed"}}
                """)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("INVALID_INPUT"));
        verifyNoInteractions(catalog);
    }

    @Test
    void hidesUnavailableAssetsAndKeepsMachineReadableClassification() throws Exception {
        when(catalog.version(actor, Type.skill, "71", "45")).thenThrow(CatalogException.unavailable());
        mvc.perform(get(ROOT + "/skill/71/versions/45")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(404))
                .andExpect(jsonPath("$.errorCode").value("RESOURCE_UNAVAILABLE"))
                .andExpect(jsonPath("$.data").doesNotExist());
    }
}
