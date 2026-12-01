package com.iflytek.skillhub.controller.governance.ingest;

import com.fasterxml.jackson.databind.JsonNode;
import com.iflytek.skillhub.auth.rbac.PlatformPrincipal;
import com.iflytek.skillhub.domain.governance.CatalogAsset;
import com.iflytek.skillhub.domain.governance.CatalogAsset.AssetRef;
import com.iflytek.skillhub.domain.governance.CatalogAsset.Type;
import com.iflytek.skillhub.domain.governance.CatalogAsset.VersionRef;
import com.iflytek.skillhub.domain.governance.feedback.RunFeedback.*;
import com.iflytek.skillhub.domain.governance.feedback.RunFeedbackRepository.ApprovedSummary;
import com.iflytek.skillhub.domain.governance.ingest.GovernanceFailure;
import com.iflytek.skillhub.domain.governance.ingest.RunEvent.Evidence;
import com.iflytek.skillhub.domain.governance.ingest.RunProjection.State;
import com.iflytek.skillhub.dto.ApiResponse;
import com.iflytek.skillhub.dto.ApiResponseFactory;
import com.iflytek.skillhub.dto.GovernanceRunReadDtos.*;
import com.iflytek.skillhub.service.governance.ingest.GovernanceIngestSettings;
import com.iflytek.skillhub.service.governance.runs.GovernanceFeedback;
import com.iflytek.skillhub.service.governance.runs.GovernanceRuns;
import com.iflytek.skillhub.service.governance.runs.RunReadFilter;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.servlet.http.HttpServletRequest;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.dao.DataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.TransactionException;
import org.springframework.validation.BindException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import static com.iflytek.skillhub.domain.governance.ingest.GovernanceFailure.Reason.*;

@RestController
@RequestMapping("/api/v1/governance")
class GovernanceRunReadController {
    private static final int MAX_BODY_BYTES = 4096;
    private static final Set<String> FILTERS = Set.of("from", "to", "assetType", "stableId", "immutableVersionId",
            "sourceId", "evidence", "state", "actorId");
    private static final Set<String> SUMMARY_PARAMETERS = Set.of("from", "to", "assetType", "stableId",
            "immutableVersionId", "sourceId", "evidence", "state", "actorId", "aggregate");
    private static final Set<String> PAGING = Set.of("page", "size");
    private static final Set<String> FEEDBACK_TARGET = Set.of("sourceId", "runId", "assetType", "stableId", "immutableVersionId");
    private static final Pattern RFC_3339 = Pattern.compile(
            "\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(?:\\.\\d{1,9})?(?:Z|[+-]\\d{2}:\\d{2})");
    private static final Pattern FEEDBACK_ID = Pattern.compile("[1-9][0-9]{0,18}");
    private static final Pattern ACTOR_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_.:+@~-]{0,127}");

    private final GovernanceRuns runs;
    private final GovernanceFeedback feedback;
    private final GovernanceIngestSettings settings;
    private final GovernanceJson json;
    private final GovernanceHttpErrors errors;
    private final ApiResponseFactory responses;

    GovernanceRunReadController(GovernanceRuns runs, GovernanceFeedback feedback, GovernanceIngestSettings settings,
                                GovernanceJson json, GovernanceHttpErrors errors, ApiResponseFactory responses) {
        this.runs = runs;
        this.feedback = feedback;
        this.settings = settings;
        this.json = json;
        this.errors = errors;
        this.responses = responses;
    }

    @GetMapping("/runs")
    @Operation(operationId = "listGovernanceRuns", description = "Requires governance:run:read. "
            + "Paired RFC 3339 from/to select [from,to), at most 90 days. The default is the last 30 days.")
    ApiResponse<RunPage<RunItem>> list(@AuthenticationPrincipal PlatformPrincipal principal,
                                      @ParameterObject @ModelAttribute Query filters,
                                      @Parameter(description = "Zero-based page") @RequestParam(defaultValue = "0") int page,
                                      @Parameter(description = "Page size, 1–100") @RequestParam(defaultValue = "20") int size,
                                      HttpServletRequest request) {
        validateQuery(request, FILTERS, true);
        validatePage(page, size);
        return responses.ok("response.success.read", runs.list(principal, filters.parse(), page, size));
    }

    @GetMapping("/runs/summary")
    @Operation(operationId = "summarizeGovernanceRuns", description = "Requires governance:run:read. "
            + "Use aggregate=true to request only the previous UTC month in the aggregate grant scope. "
            + "Aggregate summaries reject filters and suppress small cohorts.")
    ApiResponse<RunSummary> summary(@AuthenticationPrincipal PlatformPrincipal principal,
                                    @ParameterObject @ModelAttribute Query filters,
                                    @RequestParam(defaultValue = "false") boolean aggregate, HttpServletRequest request) {
        validateQuery(request, SUMMARY_PARAMETERS, false);
        return responses.ok("response.success.read", runs.summary(principal, filters.parse(), aggregate));
    }

    @GetMapping("/runs/{sourceId}/{runId}")
    @Operation(operationId = "getGovernanceRun", description = "Requires governance:run:read and Run detail access.")
    ApiResponse<RunDetail> detail(@AuthenticationPrincipal PlatformPrincipal principal,
                                  @PathVariable String sourceId, @PathVariable String runId,
                                  @RequestParam(defaultValue = "0") int feedbackPage, HttpServletRequest request) {
        validateQuery(request, Set.of("feedbackPage"), false);
        validatePage(feedbackPage, 20);
        return responses.ok("response.success.read", runs.detail(principal, runRef(sourceId, runId), feedbackPage));
    }

    @GetMapping("/feedback/versions/{assetType}/{stableId}/{immutableVersionId}")
    @Operation(operationId = "listGovernanceVersionFeedback", description = "Requires governance:asset:read, "
            + "visibility of the exact version and author or assignee access.")
    ApiResponse<RunPage<FeedbackEntry>> versionFeedback(@AuthenticationPrincipal PlatformPrincipal principal,
                        @PathVariable Type assetType, @PathVariable String stableId, @PathVariable String immutableVersionId,
                        @Parameter(description = "Zero-based page") @RequestParam(defaultValue = "0") int page,
                        @Parameter(description = "Page size, 1–100") @RequestParam(defaultValue = "20") int size,
                        HttpServletRequest request) {
        validateQuery(request, Set.of(), true);
        validatePage(page, size);
        var ref = versionRef(settings.registryId(), assetType, stableId, immutableVersionId);
        return responses.ok("response.success.read", feedback.version(principal, ref, page, size));
    }

    @GetMapping("/feedback/options")
    @Operation(operationId = "listGovernanceFeedbackOptions", description = "Approved summaries for exactly one visible "
            + "Run or fixed version, available with the feedback scope and an explicit L2 submission grant.")
    ApiResponse<List<ApprovedSummary>> feedbackOptions(@AuthenticationPrincipal PlatformPrincipal principal,
                            @ParameterObject @ModelAttribute OptionsTarget target, HttpServletRequest request) {
        validateQuery(request, FEEDBACK_TARGET, false);
        return responses.ok("response.success.read", feedback.options(principal, target.parse(settings.registryId())));
    }

    @PostMapping("/feedback")
    @Operation(operationId = "createGovernanceFeedback", description = "Requires governance:feedback:write and an L2 grant. "
            + "The target contains exactly one of runRef or versionRef. The summary must match the approved L2 policy.",
            requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = FeedbackCreateRequest.class))))
    ApiResponse<FeedbackEntry> create(@AuthenticationPrincipal PlatformPrincipal principal, HttpServletRequest request) {
        JsonNode body = json.read(request, MAX_BODY_BYTES);
        GovernanceJson.fields(body, Set.of("target", "category", "summary"), Set.of("rating"));
        var category = GovernanceJson.enumValue(body, "category", Category.class);
        Integer rating = body.has("rating") ? (int) positive(body.get("rating"), 5) : null;
        String summary = text(body, "summary");
        if (summary.isBlank() || summary.codePointCount(0, summary.length()) > 240
                || summary.codePoints().anyMatch(Character::isISOControl)) {
            throw INVALID_INPUT.failure();
        }
        var input = new FeedbackCreateRequest(target(body.get("target")), category, rating, summary);
        return responses.ok("response.success.created", feedback.create(principal, input));
    }

    @PatchMapping("/feedback/{feedbackId}")
    @Operation(operationId = "updateGovernanceFeedback", description = "Requires governance:feedback:write and current assignment. "
            + "Supply expectedRevision and at least one of status or assigneeId.",
            requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = FeedbackUpdateRequest.class))))
    ApiResponse<FeedbackEntry> update(@AuthenticationPrincipal PlatformPrincipal principal,
                                      @PathVariable String feedbackId, HttpServletRequest request) {
        long id = parseFeedbackId(feedbackId);
        JsonNode body = json.read(request, MAX_BODY_BYTES);
        GovernanceJson.fields(body, Set.of("expectedRevision"), Set.of("assigneeId", "status"));
        if (!body.has("assigneeId") && !body.has("status")) {
            throw INVALID_INPUT.failure();
        }
        String assignee = body.has("assigneeId") ? actorId(text(body, "assigneeId")) : null;
        Status status = body.has("status") ? GovernanceJson.enumValue(body, "status", Status.class) : null;
        var input = new FeedbackUpdateRequest(assignee, status, positive(body.get("expectedRevision"), Long.MAX_VALUE));
        return responses.ok("response.success.updated", feedback.update(principal, id, input));
    }

    @ExceptionHandler(GovernanceFailure.class)
    ResponseEntity<ApiResponse<Void>> failure(GovernanceFailure error) {
        return errors.failure(error);
    }

    @ExceptionHandler({MethodArgumentTypeMismatchException.class, ServletRequestBindingException.class, BindException.class})
    ResponseEntity<ApiResponse<Void>> malformed() {
        return failure(INVALID_INPUT.failure());
    }

    @ExceptionHandler({DataAccessException.class, TransactionException.class})
    ResponseEntity<ApiResponse<Void>> persistence(RuntimeException error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql && "40001".equals(sql.getSQLState())) {
                return failure(CONFLICT.failure());
            }
        }
        return errors.unavailable();
    }

    private static FeedbackTarget target(JsonNode body) {
        GovernanceJson.fields(body, Set.of(), Set.of("runRef", "versionRef"));
        if (body.size() != 1) {
            throw INVALID_INPUT.failure();
        }
        if (body.has("runRef")) {
            JsonNode ref = body.get("runRef");
            GovernanceJson.fields(ref, Set.of("sourceId", "runId"), Set.of());
            return new FeedbackTarget(runRef(text(ref, "sourceId"), text(ref, "runId")), null);
        }
        JsonNode ref = body.get("versionRef");
        GovernanceJson.fields(ref, Set.of("assetRef", "immutableVersionId"), Set.of());
        JsonNode asset = ref.get("assetRef");
        GovernanceJson.fields(asset, Set.of("registryId", "assetType", "stableId"), Set.of());
        String registry = text(asset, "registryId");
        if (!CatalogAsset.validId(registry)) {
            throw INVALID_INPUT.failure();
        }
        return new FeedbackTarget(null, versionRef(registry, GovernanceJson.enumValue(asset, "assetType", Type.class),
                text(asset, "stableId"), text(ref, "immutableVersionId")));
    }

    private static VersionRef versionRef(String registry, Type type, String asset, String version) {
        if (!CatalogAsset.validId(asset) || !CatalogAsset.fixedId(version)) {
            throw INVALID_INPUT.failure();
        }
        return new VersionRef(new AssetRef(registry, type, asset), version);
    }

    private static RunRef runRef(String source, String run) {
        return new RunRef(GovernanceJson.checkedId(source), GovernanceJson.checkedId(run));
    }

    private static String text(JsonNode body, String key) {
        JsonNode value = body.path(key);
        if (!value.isTextual()) {
            throw INVALID_INPUT.failure();
        }
        return value.textValue();
    }

    private static long positive(JsonNode value, long max) {
        if (!value.isIntegralNumber() || !value.canConvertToLong() || value.longValue() < 1 || value.longValue() > max) {
            throw INVALID_INPUT.failure();
        }
        return value.longValue();
    }

    private static long parseFeedbackId(String value) {
        if (!FEEDBACK_ID.matcher(value).matches()) {
            throw INVALID_INPUT.failure();
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException invalid) {
            throw INVALID_INPUT.failure();
        }
    }

    private static String actorId(String id) {
        if (!ACTOR_ID.matcher(id).matches()) {
            throw INVALID_INPUT.failure();
        }
        return id;
    }

    private static Instant instant(String value) {
        if (value == null) {
            return null;
        }
        if (!RFC_3339.matcher(value).matches()) {
            throw INVALID_INPUT.failure();
        }
        try {
            return OffsetDateTime.parse(value).toInstant();
        } catch (DateTimeParseException invalid) {
            throw INVALID_INPUT.failure();
        }
    }

    private static <E extends Enum<E>> E enumValue(String value, Class<E> type) {
        if (value == null) {
            return null;
        }
        for (E option : type.getEnumConstants()) {
            if (option.name().toLowerCase(Locale.ROOT).equals(value)) {
                return option;
            }
        }
        throw INVALID_INPUT.failure();
    }

    private static void validateQuery(HttpServletRequest request, Set<String> fields, boolean paging) {
        request.getParameterMap().forEach((key, values) -> {
            if ((!fields.contains(key) && (!paging || !PAGING.contains(key))) || values.length != 1 || values[0].isEmpty()) {
                throw INVALID_INPUT.failure();
            }
        });
    }

    private static void validatePage(int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw INVALID_INPUT.failure();
        }
    }

    record Query(String from, String to, Type assetType, String stableId, String immutableVersionId,
                 String sourceId, String evidence, String state, String actorId) {
        RunReadFilter parse() {
            if ((stableId != null && !CatalogAsset.validId(stableId))
                    || (immutableVersionId != null && !CatalogAsset.fixedId(immutableVersionId))) {
                throw INVALID_INPUT.failure();
            }
            return new RunReadFilter(instant(from), instant(to), assetType, stableId, immutableVersionId,
                    sourceId == null ? null : GovernanceJson.checkedId(sourceId), enumValue(evidence, Evidence.class),
                    enumValue(state, State.class), actorId == null ? null : GovernanceRunReadController.actorId(actorId));
        }
    }

    record OptionsTarget(String sourceId, String runId, Type assetType, String stableId, String immutableVersionId) {
        FeedbackTarget parse(String registry) {
            if (sourceId != null && runId != null && assetType == null && stableId == null && immutableVersionId == null) {
                return new FeedbackTarget(runRef(sourceId, runId), null);
            }
            if (sourceId == null && runId == null && assetType != null && stableId != null && immutableVersionId != null) {
                return new FeedbackTarget(null, versionRef(registry, assetType, stableId, immutableVersionId));
            }
            throw INVALID_INPUT.failure();
        }
    }
}
