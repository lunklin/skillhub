package com.iflytek.skillhub.domain.governance.ingest;

import com.iflytek.skillhub.domain.shared.exception.LocalizedDomainException;

/** Safe machine-readable failures at the governance intake boundary. */
public final class GovernanceFailure extends LocalizedDomainException {
    public enum Reason {
        INVALID_INPUT(400), UNSUPPORTED_SCHEMA(400), UNAUTHENTICATED(401),
        FORBIDDEN(403), SOURCE_DISABLED(403), RESOURCE_UNAVAILABLE(404), CONFLICT(409),
        PAYLOAD_TOO_LARGE(413), RATE_LIMITED(429), TEMPORARY_UNAVAILABLE(503), INGEST_DISABLED(503);

        final int status;

        Reason(int status) {
            this.status = status;
        }

        public GovernanceFailure failure() {
            return new GovernanceFailure(this);
        }
    }

    private final Reason reason;

    private GovernanceFailure(Reason reason) {
        super("error.governance.ingest." + reason.name());
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }

    @Override
    public int statusCode() {
        return reason.status;
    }
}
