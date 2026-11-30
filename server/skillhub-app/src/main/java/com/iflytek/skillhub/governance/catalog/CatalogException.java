package com.iflytek.skillhub.governance.catalog;

import com.iflytek.skillhub.domain.shared.exception.LocalizedDomainException;
import org.springframework.http.HttpStatus;

final class CatalogException extends LocalizedDomainException {
    private final HttpStatus status;
    private final String code;

    private CatalogException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    static CatalogException invalid() {
        return new CatalogException(HttpStatus.BAD_REQUEST, "INVALID_INPUT", "error.catalog.invalid");
    }

    static CatalogException unauthenticated() {
        return new CatalogException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "error.catalog.unauthenticated");
    }

    static CatalogException forbidden() {
        return new CatalogException(HttpStatus.FORBIDDEN, "FORBIDDEN", "error.catalog.forbidden");
    }

    static CatalogException unavailable() {
        return new CatalogException(HttpStatus.NOT_FOUND, "RESOURCE_UNAVAILABLE", "error.catalog.unavailable");
    }

    static CatalogException conflict() {
        return new CatalogException(HttpStatus.CONFLICT, "CONFLICT", "error.request.conflict");
    }

    static CatalogException disabled() {
        return new CatalogException(HttpStatus.SERVICE_UNAVAILABLE, "TEMPORARY_UNAVAILABLE", "error.catalog.disabled");
    }

    @Override public int statusCode() { return status.value(); }

    HttpStatus status() { return status; }
    String code() { return code; }
}
