package com.iflytek.skillhub.service.governance.ingest;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/** Limits for the default-off pilot intake. Values are configurable within bounded ranges. */
@ConfigurationProperties("skillhub.governance")
public record GovernanceIngestSettings(@DefaultValue("") String registryId, @DefaultValue Ingest ingest) {
    public GovernanceIngestSettings {
        if (ingest.enabled() && (registryId == null || !registryId.matches("[A-Za-z0-9][A-Za-z0-9_.~-]{0,127}"))) {
            throw new IllegalArgumentException("An enabled governance receiver requires a registry ID");
        }
    }

    public record Ingest(@DefaultValue("false") boolean enabled,
                         @DefaultValue("8192") int maxBodyBytes,
                         @DefaultValue("60") int requestsPerMinute,
                         @DefaultValue("256") int maxEventsPerRun,
                         @DefaultValue("5m") Duration maxFutureSkew,
                         @DefaultValue("24h") Duration incompleteAfter) {
        public Ingest {
            if (maxBodyBytes < 1024 || maxBodyBytes > 65_536
                    || requestsPerMinute < 1 || requestsPerMinute > 600
                    || maxEventsPerRun < 2 || maxEventsPerRun > 1024
                    || maxFutureSkew.isNegative() || maxFutureSkew.compareTo(Duration.ofHours(1)) > 0
                    || incompleteAfter.isNegative() || incompleteAfter.isZero()
                    || incompleteAfter.compareTo(Duration.ofDays(30)) > 0) {
                throw new IllegalArgumentException("Invalid governance intake bounds");
            }
        }
    }
}
