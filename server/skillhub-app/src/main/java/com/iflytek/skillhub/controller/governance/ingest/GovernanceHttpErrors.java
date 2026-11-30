package com.iflytek.skillhub.controller.governance.ingest;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.iflytek.skillhub.domain.governance.ingest.GovernanceFailure;
import com.iflytek.skillhub.domain.governance.ingest.GovernanceIngestRepository;
import com.iflytek.skillhub.dto.ApiResponse;
import com.iflytek.skillhub.dto.ApiResponseFactory;
import com.iflytek.skillhub.observability.RequestIdAccessor;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.io.IOException;

import static com.iflytek.skillhub.domain.governance.ingest.GovernanceFailure.Reason.*;

@Order(-1)
@RestControllerAdvice(assignableTypes = {GovernanceRunEventsController.class, GovernanceSourcesController.class})
class GovernanceHttpErrors {
    private static final Logger LOG = LoggerFactory.getLogger(GovernanceHttpErrors.class);

    private final ApiResponseFactory responses;
    private final ObjectMapper mapper;
    private final GovernanceIngestRepository repository;
    private final RequestIdAccessor requestId;
    private final MessageSource messages;

    GovernanceHttpErrors(ApiResponseFactory responses, ObjectMapper mapper, GovernanceIngestRepository repository,
                         RequestIdAccessor requestId, MessageSource messages) {
        this.responses = responses;
        this.mapper = mapper;
        this.repository = repository;
        this.requestId = requestId;
        this.messages = messages;
    }

    @ExceptionHandler(GovernanceFailure.class)
    ResponseEntity<ApiResponse<Void>> failure(GovernanceFailure error) {
        return ResponseEntity.status(error.statusCode()).headers(headers(error)).body(body(error));
    }

    @ExceptionHandler({MethodArgumentTypeMismatchException.class, ServletRequestBindingException.class})
    ResponseEntity<ApiResponse<Void>> malformed() {
        return failure(INVALID_INPUT.failure());
    }

    @ExceptionHandler({DataAccessException.class, TransactionException.class})
    ResponseEntity<ApiResponse<Void>> unavailable() {
        LOG.warn("Governance persistence unavailable [requestId={}]", requestId.current());
        return failure(TEMPORARY_UNAVAILABLE.failure());
    }

    void write(HttpServletResponse response, GovernanceFailure error) throws IOException {
        response.setStatus(error.statusCode());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        headers(error).forEach((key, values) -> values.forEach(value -> response.addHeader(key, value)));
        mapper.writeValue(response.getOutputStream(), body(error));
    }

    void recordRejection(long sourceKey, GovernanceFailure error) {
        // Called outside the receipt transaction, after rollback or before the transaction started.
        // Quality persistence failure must not replace the original refusal or disclose input.
        try {
            repository.count(sourceKey, error.reason().name());
        } catch (DataAccessException ex) {
            LOG.warn("Governance rejection counter unavailable [requestId={}, reason={}]", requestId.current(), error.reason());
        }
    }

    private ApiResponse<Void> body(GovernanceFailure error) {
        String msg = messages.getMessage(error.messageCode(), null, error.reason().name(), LocaleContextHolder.getLocale());
        ApiResponse<Void> base = responses.errorMessage(error.statusCode(), msg);
        return new ApiResponse<>(base.code(), base.msg(), null, base.timestamp(), base.requestId(), error.reason().name(), null);
    }

    private static HttpHeaders headers(GovernanceFailure error) {
        HttpHeaders headers = new HttpHeaders();
        if (error.reason() == RATE_LIMITED) {
            headers.set(HttpHeaders.RETRY_AFTER, "60");
        }
        if (error.reason() == UNAUTHENTICATED) {
            headers.set(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        }
        return headers;
    }
}
