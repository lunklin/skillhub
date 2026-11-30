package com.iflytek.skillhub.governance.catalog;

import static com.iflytek.skillhub.domain.governance.CatalogAsset.*;
import static com.iflytek.skillhub.governance.catalog.CatalogDtos.*;

import com.iflytek.skillhub.auth.rbac.PlatformPrincipal;
import com.iflytek.skillhub.dto.ApiResponse;
import com.iflytek.skillhub.dto.ApiResponseFactory;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Set;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.BindException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestController
@RequestMapping("/api/v1/governance/assets")
public class CatalogController {
    private static final int MAX_SIZE = 100;
    private static final Set<String> FILTERS = Set.of("q", "assetType", "namespace", "ownerId", "businessCategory",
            "state", "sourceMode");
    private static final Set<String> PAGING = Set.of("page", "size");

    private final CatalogService catalog;
    private final ApiResponseFactory responses;

    public CatalogController(CatalogService catalog, ApiResponseFactory responses) {
        this.catalog = catalog;
        this.responses = responses;
    }

    @GetMapping("/capabilities")
    @Operation(operationId = "getGovernanceCatalogCapabilities")
    public ApiResponse<Capabilities> capabilities(@AuthenticationPrincipal PlatformPrincipal actor,
                                                   HttpServletRequest request) {
        validateQuery(request, Set.of(), false);
        return responses.ok("response.success.read", catalog.capabilities(actor));
    }

    @GetMapping
    @Operation(operationId = "listGovernanceAssets")
    public ApiResponse<Page<Asset>> list(
            @AuthenticationPrincipal PlatformPrincipal actor, @ParameterObject @ModelAttribute Filters filters,
            @Parameter(description = "Zero-based page number") @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Page size, 1–100") @RequestParam(defaultValue = "20") int size,
            HttpServletRequest request) {
        validateQuery(request, FILTERS, true);
        validatePage(page, size);
        return responses.ok("response.success.read", catalog.list(actor, filters, page, size));
    }

    @GetMapping("/summary")
    @Operation(operationId = "summarizeGovernanceAssets")
    public ApiResponse<Summary> summary(
            @AuthenticationPrincipal PlatformPrincipal actor, @ParameterObject @ModelAttribute Filters filters,
            HttpServletRequest request) {
        validateQuery(request, FILTERS, false);
        return responses.ok("response.success.read", catalog.summary(actor, filters));
    }

    @PostMapping
    @Operation(operationId = "registerGovernanceAsset")
    public ApiResponse<DraftResult> register(@AuthenticationPrincipal PlatformPrincipal actor,
            @RequestBody RegisterRequest input, HttpServletRequest request) {
        validateQuery(request, Set.of(), false);
        return responses.ok("response.success.created", catalog.register(actor, input));
    }

    @GetMapping("/{assetType}/{stableId}")
    @Operation(operationId = "getGovernanceAsset")
    public ApiResponse<Asset> asset(@AuthenticationPrincipal PlatformPrincipal actor,
            @PathVariable Type assetType, @PathVariable String stableId, HttpServletRequest request) {
        validateQuery(request, Set.of(), false);
        return responses.ok("response.success.read", catalog.asset(actor, assetType, stableId));
    }

    @GetMapping("/{assetType}/{stableId}/versions")
    @Operation(operationId = "listGovernanceAssetVersions")
    public ApiResponse<Page<Draft>> versions(@AuthenticationPrincipal PlatformPrincipal actor,
            @PathVariable Type assetType, @PathVariable String stableId,
            @Parameter(description = "Zero-based page number") @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Page size, 1–100") @RequestParam(defaultValue = "20") int size,
            HttpServletRequest request) {
        validateQuery(request, Set.of(), true);
        validatePage(page, size);
        return responses.ok("response.success.read", catalog.versions(actor, assetType, stableId, page, size));
    }

    @PostMapping("/{assetType}/{stableId}/versions")
    @Operation(operationId = "createGovernanceAssetVersion")
    public ApiResponse<Draft> addVersion(@AuthenticationPrincipal PlatformPrincipal actor,
            @PathVariable Type assetType, @PathVariable String stableId, @RequestBody VersionRequest input,
            HttpServletRequest request) {
        validateQuery(request, Set.of(), false);
        return responses.ok("response.success.created", catalog.addVersion(actor, assetType, stableId, input));
    }

    @GetMapping("/{assetType}/{stableId}/versions/{immutableVersionId}")
    @Operation(operationId = "getGovernanceAssetVersion")
    public ApiResponse<Draft> version(@AuthenticationPrincipal PlatformPrincipal actor,
            @PathVariable Type assetType, @PathVariable String stableId, @PathVariable String immutableVersionId,
            HttpServletRequest request) {
        validateQuery(request, Set.of(), false);
        return responses.ok("response.success.read", catalog.version(actor, assetType, stableId, immutableVersionId));
    }

    @PatchMapping("/{assetType}/{stableId}/versions/{immutableVersionId}")
    @Operation(operationId = "updateGovernanceAssetVersion")
    public ApiResponse<Draft> editVersion(@AuthenticationPrincipal PlatformPrincipal actor,
            @PathVariable Type assetType, @PathVariable String stableId, @PathVariable String immutableVersionId,
            @RequestBody EditRequest input, HttpServletRequest request) {
        validateQuery(request, Set.of(), false);
        return responses.ok("response.success.updated", catalog.editVersion(actor, assetType, stableId, immutableVersionId, input));
    }

    @GetMapping("/{assetType}/{stableId}/versions/{immutableVersionId}/diff")
    @Operation(operationId = "diffGovernanceAssetVersions", description = "Requires " + CatalogService.READ + ".")
    public ApiResponse<VersionDiff> diff(@AuthenticationPrincipal PlatformPrincipal actor,
            @PathVariable Type assetType, @PathVariable String stableId, @PathVariable String immutableVersionId,
            @RequestParam String againstVersionId, HttpServletRequest request) {
        validateQuery(request, Set.of("againstVersionId"), false);
        return responses.ok("response.success.read",
                catalog.diff(actor, assetType, stableId, immutableVersionId, againstVersionId));
    }

    @GetMapping("/{assetType}/{stableId}/versions/{immutableVersionId}/dependencies")
    @Operation(operationId = "listGovernanceAssetVersionDependencies",
            description = "Requires " + CatalogService.READ + ". " + CatalogRelationGraph.QUERY_LIMITS)
    public ApiResponse<RelationPage> dependencies(@AuthenticationPrincipal PlatformPrincipal actor,
            @PathVariable Type assetType, @PathVariable String stableId, @PathVariable String immutableVersionId,
            @Parameter(description = "Maximum traversal depth, 1–5") @RequestParam(defaultValue = "1") int depth,
            @Parameter(description = "Zero-based page number") @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Page size, 1–100") @RequestParam(defaultValue = "20") int size,
            HttpServletRequest request) {
        validateQuery(request, Set.of("depth"), true);
        return responses.ok("response.success.read",
                catalog.relations(actor, assetType, stableId, immutableVersionId, false, depth, page, size));
    }

    @GetMapping("/{assetType}/{stableId}/versions/{immutableVersionId}/impact")
    @Operation(operationId = "getGovernanceAssetVersionImpact",
            description = "Requires " + CatalogService.READ + ". " + CatalogRelationGraph.QUERY_LIMITS)
    public ApiResponse<RelationPage> impact(@AuthenticationPrincipal PlatformPrincipal actor,
            @PathVariable Type assetType, @PathVariable String stableId, @PathVariable String immutableVersionId,
            @Parameter(description = "Maximum traversal depth, 1–5") @RequestParam(defaultValue = "1") int depth,
            @Parameter(description = "Zero-based page number") @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Page size, 1–100") @RequestParam(defaultValue = "20") int size,
            HttpServletRequest request) {
        validateQuery(request, Set.of("depth"), true);
        return responses.ok("response.success.read",
                catalog.relations(actor, assetType, stableId, immutableVersionId, true, depth, page, size));
    }

    @PostMapping("/{assetType}/{stableId}/versions/{immutableVersionId}/submit")
    @Operation(operationId = "submitGovernanceAssetVersion", description = "Requires " + CatalogService.DRAFT + ".")
    public ApiResponse<Draft> submit(@AuthenticationPrincipal PlatformPrincipal actor,
            @PathVariable Type assetType, @PathVariable String stableId, @PathVariable String immutableVersionId,
            @RequestBody SubmitRequest input, HttpServletRequest request) {
        validateQuery(request, Set.of(), false);
        return responses.ok("response.success.updated", catalog.submit(actor, assetType, stableId, immutableVersionId, input));
    }

    @PostMapping("/{assetType}/{stableId}/versions/{immutableVersionId}/review")
    @Operation(operationId = "reviewGovernanceAssetVersion", description = "Requires " + CatalogService.REVIEW + ".")
    public ApiResponse<ReviewResult> review(@AuthenticationPrincipal PlatformPrincipal actor,
            @PathVariable Type assetType, @PathVariable String stableId, @PathVariable String immutableVersionId,
            @RequestBody ReviewRequest input, HttpServletRequest request) {
        validateQuery(request, Set.of(), false);
        return responses.ok("response.success.updated", catalog.review(actor, assetType, stableId, immutableVersionId, input));
    }

    private void validateQuery(HttpServletRequest request, Set<String> accepted, boolean paginated) {
        request.getParameterMap().forEach((key, values) -> {
            if (values.length != 1 || (!accepted.contains(key) && !(paginated && PAGING.contains(key)))) {
                throw CatalogException.invalid();
            }
        });
    }

    private void validatePage(int page, int size) {
        if (page < 0 || size < 1 || size > MAX_SIZE) {
            throw CatalogException.invalid();
        }
    }

    @ExceptionHandler(CatalogException.class)
    ResponseEntity<ApiResponse<Void>> rejected(CatalogException exception) {
        ApiResponse<Void> base = responses.error(exception.statusCode(), exception.messageCode());
        return ResponseEntity.status(exception.status()).body(new ApiResponse<>(base.code(), base.msg(), null,
                base.timestamp(), base.requestId(), exception.code(), null));
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class, BindException.class,
            MissingServletRequestParameterException.class})
    ResponseEntity<ApiResponse<Void>> malformed() {
        return rejected(CatalogException.invalid());
    }

    @ExceptionHandler(TransientDataAccessException.class)
    ResponseEntity<ApiResponse<Void>> temporarilyUnavailable() {
        return rejected(CatalogException.disabled());
    }
}
