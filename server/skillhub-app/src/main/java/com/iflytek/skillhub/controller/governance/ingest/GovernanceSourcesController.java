package com.iflytek.skillhub.controller.governance.ingest;

import com.fasterxml.jackson.databind.JsonNode;
import com.iflytek.skillhub.auth.rbac.PlatformPrincipal;
import com.iflytek.skillhub.domain.governance.ingest.GovernanceSource.Classification;
import com.iflytek.skillhub.domain.governance.ingest.RunEvent.Evidence;
import com.iflytek.skillhub.domain.governance.ingest.RunEvent.VersionRef;
import com.iflytek.skillhub.dto.ApiResponse;
import com.iflytek.skillhub.dto.ApiResponseFactory;
import com.iflytek.skillhub.service.governance.ingest.GovernanceSources;
import com.iflytek.skillhub.service.governance.ingest.GovernanceSources.CredentialState;
import com.iflytek.skillhub.service.governance.ingest.GovernanceSources.Details;
import com.iflytek.skillhub.service.governance.ingest.GovernanceSources.IssuedCredential;
import com.iflytek.skillhub.service.governance.ingest.GovernanceSources.Listing;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Set;
import java.util.UUID;

import static com.iflytek.skillhub.domain.governance.ingest.GovernanceFailure.Reason.*;

@RestController
@RequestMapping("/api/v1/governance/sources")
class GovernanceSourcesController {
    private static final int MAX_BODY_BYTES = 32_768;

    private final GovernanceSources sources;
    private final GovernanceJson json;
    private final ApiResponseFactory responses;

    GovernanceSourcesController(GovernanceSources sources, GovernanceJson json, ApiResponseFactory responses) {
        this.sources = sources;
        this.json = json;
        this.responses = responses;
    }

    @GetMapping
    @Operation(operationId = "listGovernanceSources")
    ApiResponse<Listing> list(@AuthenticationPrincipal PlatformPrincipal principal,
                              @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size,
                              HttpServletRequest request) {
        if (!Set.of("page", "size").containsAll(request.getParameterMap().keySet())
                || request.getParameterMap().values().stream().anyMatch(values -> values.length != 1)) {
            throw INVALID_INPUT.failure();
        }
        return responses.ok("response.success.read", sources.list(principal, page, size));
    }

    @GetMapping("/{sourceId}")
    @Operation(operationId = "getGovernanceSource")
    ApiResponse<Details> details(@AuthenticationPrincipal PlatformPrincipal principal, @PathVariable String sourceId,
                                 HttpServletRequest request) {
        withoutQuery(request);
        return responses.ok("response.success.read", sources.get(principal, GovernanceJson.checkedId(sourceId)));
    }

    @PostMapping
    @Operation(operationId = "registerGovernanceSource", summary = "Register a disabled source", description = "Requires governance:source:manage and namespace delegation.",
            requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
                    content = @Content(mediaType = "application/json", schema = @Schema(implementation = GovernanceSources.Registration.class))))
    ApiResponse<Details> register(@AuthenticationPrincipal PlatformPrincipal principal, HttpServletRequest request) {
        GovernanceSources.operator(principal);
        JsonNode body = json.read(request, MAX_BODY_BYTES);
        GovernanceJson.fields(body, Set.of("sourceId", "namespace", "classification", "maxEvidence", "supportsPause", "versions"), Set.of());
        var versions = new ArrayList<VersionRef>();
        JsonNode scope = body.path("versions");
        if (!scope.isArray() || scope.isEmpty() || scope.size() > 64) {
            throw INVALID_INPUT.failure();
        }
        scope.forEach(value -> versions.add(GovernanceJson.version(value)));
        var registration = new GovernanceSources.Registration(GovernanceJson.id(body, "sourceId"),
                GovernanceJson.id(body, "namespace"), classification(body),
                GovernanceJson.enumValue(body, "maxEvidence", Evidence.class),
                GovernanceJson.bool(body, "supportsPause"), versions);
        return responses.ok("response.success.created", sources.register(principal, registration));
    }

    @PatchMapping("/{sourceId}")
    @Operation(operationId = "updateGovernanceSource", summary = "Enable or disable a source",
            requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
                    content = @Content(mediaType = "application/json", schema = @Schema(implementation = EnableRequest.class))))
    ApiResponse<Details> enable(@AuthenticationPrincipal PlatformPrincipal principal, @PathVariable String sourceId,
                                HttpServletRequest request) {
        GovernanceSources.operator(principal);
        JsonNode body = json.read(request, MAX_BODY_BYTES);
        GovernanceJson.fields(body, Set.of("enabled"), Set.of());
        return responses.ok("response.success.updated", sources.setEnabled(
                principal, GovernanceJson.checkedId(sourceId), GovernanceJson.bool(body, "enabled")));
    }

    @PostMapping("/{sourceId}/credentials")
    @Operation(operationId = "rotateGovernanceSourceCredential", summary = "Rotate a source credential and return its secret once",
            requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
                    content = @Content(mediaType = "application/json", schema = @Schema(implementation = IssueRequest.class))))
    ApiResponse<IssuedCredential> rotate(@AuthenticationPrincipal PlatformPrincipal principal, @PathVariable String sourceId,
                                         HttpServletRequest request, HttpServletResponse response) {
        GovernanceSources.operator(principal);
        JsonNode body = json.read(request, MAX_BODY_BYTES);
        GovernanceJson.fields(body, Set.of("expiresAt"), Set.of());
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        return responses.ok("response.success.created", sources.rotate(principal, GovernanceJson.checkedId(sourceId),
                GovernanceJson.instant(body, "expiresAt")));
    }

    @PostMapping("/{sourceId}/credentials/{credentialId}/revoke")
    @Operation(operationId = "revokeGovernanceSourceCredential")
    ApiResponse<CredentialState> revoke(@AuthenticationPrincipal PlatformPrincipal principal, @PathVariable String sourceId,
                                        @PathVariable String credentialId, HttpServletRequest request) {
        withoutQuery(request);
        return responses.ok("response.success.revoked", sources.revoke(principal, GovernanceJson.checkedId(sourceId),
                credentialLocator(credentialId)));
    }

    private static String credentialLocator(String id) {
        try {
            if (id.length() != 36 || !UUID.fromString(id).toString().equals(id)) {
                throw INVALID_INPUT.failure();
            }
            return id;
        } catch (IllegalArgumentException ex) {
            throw INVALID_INPUT.failure();
        }
    }

    private static void withoutQuery(HttpServletRequest request) {
        if (request.getQueryString() != null) {
            throw INVALID_INPUT.failure();
        }
    }

    private static Classification classification(JsonNode body) {
        JsonNode value = body.path("classification");
        if (!value.isTextual()) {
            throw INVALID_INPUT.failure();
        }
        return switch (value.textValue()) {
            case "L0" -> Classification.L0;
            case "L1" -> Classification.L1;
            default -> throw INVALID_INPUT.failure();
        };
    }

    record EnableRequest(boolean enabled) {}
    record IssueRequest(Instant expiresAt) {}
}
