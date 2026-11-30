package com.iflytek.skillhub.controller.governance.ingest;

import com.iflytek.skillhub.domain.governance.ingest.GovernanceFailure;
import com.iflytek.skillhub.domain.governance.ingest.GovernanceIngestRepository.Receipt;
import com.iflytek.skillhub.domain.governance.ingest.RunEvent;
import com.iflytek.skillhub.dto.ApiResponse;
import com.iflytek.skillhub.dto.ApiResponseFactory;
import com.iflytek.skillhub.observability.RequestIdAccessor;
import com.iflytek.skillhub.service.governance.ingest.GovernanceIngestSettings;
import com.iflytek.skillhub.service.governance.ingest.GovernanceReceiver;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.dao.DataAccessException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import static com.iflytek.skillhub.domain.governance.ingest.GovernanceFailure.Reason.*;

@RestController
class GovernanceRunEventsController {
    private final GovernanceReceiver receiver;
    private final GovernanceIngestSettings settings;
    private final GovernanceJson json;
    private final ApiResponseFactory responses;
    private final GovernanceHttpErrors errors;
    private final RequestIdAccessor requestId;

    GovernanceRunEventsController(GovernanceReceiver receiver, GovernanceIngestSettings settings, GovernanceJson json,
                                  ApiResponseFactory responses, GovernanceHttpErrors errors, RequestIdAccessor requestId) {
        this.receiver = receiver;
        this.settings = settings;
        this.json = json;
        this.responses = responses;
        this.errors = errors;
        this.requestId = requestId;
    }

    @PostMapping(GovernanceIngestSecurity.PATH)
    @Operation(operationId = "receiveGovernanceRunEvent", summary = "Submit one v1 run event", description = "Requires a dedicated governance:run:ingest source credential.",
            requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
                    content = @Content(mediaType = "application/json", schema = @Schema(implementation = RunEvent.class))))
    ApiResponse<Receipt> receive(@AuthenticationPrincipal GovernanceIngestSecurity.SourceIdentity identity,
                                 HttpServletRequest request) {
        if (identity == null) {
            throw UNAUTHENTICATED.failure();
        }
        try {
            RunEvent event = json.event(request, settings.ingest().maxBodyBytes());
            return responses.ok("response.success.governance.ingest", receiver.receive(
                    identity.credential(), identity.hash(), event, requestId.current()));
        } catch (GovernanceFailure error) {
            errors.recordRejection(identity.credential().sourceKey(), error);
            throw error;
        } catch (DataAccessException | TransactionException error) {
            errors.recordRejection(identity.credential().sourceKey(), TEMPORARY_UNAVAILABLE.failure());
            throw error;
        }
    }
}
