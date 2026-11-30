package com.iflytek.skillhub.domain.governance.ingest;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;

/** Validated v1 client fields, with timestamps normalized to an instant. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record RunEvent(
        int schemaVersion, String eventId, String runId, long sequence, Type eventType,
        @JsonFormat(shape = JsonFormat.Shape.STRING) Instant occurredAt, String adapterVersion, VersionRef versionRef, String namespace,
        String resolvedVersion, Evidence evidence, String rootRunId, String parentRunId,
        Integer attempt, String packageFingerprint, String externalRevision,
        String complianceSnapshotDigest, String traceRef, ErrorCategory errorCategory, Long durationMs) {

    public record AssetRef(String registryId, AssetType assetType, String stableId) {}
    public record VersionRef(AssetRef assetRef, String immutableVersionId) {}

    public enum AssetType {
        @JsonProperty("skill") SKILL, @JsonProperty("suite") SUITE, @JsonProperty("workflow") WORKFLOW,
        @JsonProperty("agent") AGENT, @JsonProperty("tool") TOOL, @JsonProperty("contract") CONTRACT,
        @JsonProperty("prompt_rules") PROMPT_RULES, @JsonProperty("knowledge") KNOWLEDGE
    }

    public enum Evidence {
        @JsonProperty("self_reported") SELF_REPORTED,
        @JsonProperty("adapter_reported") ADAPTER_REPORTED,
        @JsonProperty("runtime_observed") RUNTIME_OBSERVED;

        public boolean permits(Evidence claimed) {
            return compareTo(claimed) >= 0;
        }
    }

    public enum Type {
        @JsonProperty("started") STARTED, @JsonProperty("paused") PAUSED, @JsonProperty("resumed") RESUMED,
        @JsonProperty("succeeded") SUCCEEDED, @JsonProperty("failed") FAILED, @JsonProperty("cancelled") CANCELLED;

        public boolean terminal() {
            return this == SUCCEEDED || this == FAILED || this == CANCELLED;
        }
    }

    public enum ErrorCategory {
        @JsonProperty("validation") VALIDATION, @JsonProperty("permission") PERMISSION,
        @JsonProperty("dependency") DEPENDENCY, @JsonProperty("timeout") TIMEOUT,
        @JsonProperty("runtime") RUNTIME, @JsonProperty("unknown") UNKNOWN
    }

    public boolean sameRunIdentity(RunEvent other) {
        return versionRef.equals(other.versionRef) && namespace.equals(other.namespace)
                && resolvedVersion.equals(other.resolvedVersion)
                && java.util.Objects.equals(rootRunId, other.rootRunId)
                && java.util.Objects.equals(parentRunId, other.parentRunId)
                && java.util.Objects.equals(attempt, other.attempt);
    }
}
