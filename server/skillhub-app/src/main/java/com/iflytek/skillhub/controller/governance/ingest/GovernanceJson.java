package com.iflytek.skillhub.controller.governance.ingest;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.iflytek.skillhub.domain.governance.ingest.RunEvent;
import com.iflytek.skillhub.domain.governance.ingest.RunEvent.AssetRef;
import com.iflytek.skillhub.domain.governance.ingest.RunEvent.Evidence;
import com.iflytek.skillhub.domain.governance.ingest.RunEvent.VersionRef;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import static com.iflytek.skillhub.domain.governance.ingest.GovernanceFailure.Reason.*;

/** Strict v1 JSON decoding after bounding the UTF-8 entity, including chunked requests. */
@Component
class GovernanceJson {
    private static final Set<String> REQUIRED_EVENT = Set.of(
            "schemaVersion", "eventId", "runId", "sequence", "eventType", "occurredAt", "adapterVersion",
            "versionRef", "namespace", "resolvedVersion", "evidence");
    private static final Set<String> OPTIONAL_EVENT = Set.of(
            "rootRunId", "parentRunId", "attempt", "packageFingerprint", "externalRevision",
            "complianceSnapshotDigest", "traceRef", "errorCategory", "durationMs");
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_.~-]{0,127}");
    private static final Pattern LABEL = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_.+~-]{0,127}");
    private static final Pattern DIGEST = Pattern.compile("sha256:[0-9a-f]{64}");
    private static final Pattern RFC_3339 = Pattern.compile(
            "\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(?:\\.\\d{1,9})?(?:Z|[+-]\\d{2}:\\d{2})");
    // Metadata excludes free text and URLs. These markers also reject known credential formats
    // that could otherwise be carried in well-formed opaque identifiers.
    private static final Pattern SECRET = Pattern.compile(
            "(?i)AKIA[0-9A-Z]{16}|ASIA[0-9A-Z]{16}|gh[pousr]_[A-Za-z0-9]{20,}"
                    + "|github_pat_|sk[-_][A-Za-z0-9_-]{20,}|shg_[A-Za-z0-9_-]{20,}"
                    + "|xox[baprs]-|AIza[A-Za-z0-9_-]{35}|eyJ[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.");

    private final ObjectReader reader;

    GovernanceJson(ObjectMapper mapper) {
        reader = mapper.readerFor(JsonNode.class).with(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
                .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    RunEvent event(HttpServletRequest request, int maxBytes) {
        JsonNode body = read(request, maxBytes);
        JsonNode schema = body.get("schemaVersion");
        if (schema == null || !schema.isIntegralNumber()) {
            throw INVALID_INPUT.failure();
        }
        if (!schema.canConvertToInt() || schema.intValue() != 1) {
            throw UNSUPPORTED_SCHEMA.failure();
        }
        fields(body, REQUIRED_EVENT, OPTIONAL_EVENT);
        String runId = id(body, "runId");
        String root = optionalId(body, "rootRunId");
        String parent = optionalId(body, "parentRunId");
        if ((root == null) != (parent == null) || runId.equals(root) || runId.equals(parent)) {
            throw INVALID_INPUT.failure();
        }
        var type = enumValue(body, "eventType", RunEvent.Type.class);
        var evidence = enumValue(body, "evidence", Evidence.class);
        Long duration = body.has("durationMs") ? number(body, "durationMs", 0, Long.MAX_VALUE) : null;
        if (duration != null && evidence != Evidence.RUNTIME_OBSERVED) {
            throw INVALID_INPUT.failure();
        }
        var error = body.has("errorCategory") ? enumValue(body, "errorCategory", RunEvent.ErrorCategory.class) : null;
        return new RunEvent(1, id(body, "eventId"), runId, number(body, "sequence", 1, Long.MAX_VALUE),
                type, instant(body, "occurredAt"), matching(body, "adapterVersion", LABEL),
                version(body.get("versionRef")), id(body, "namespace"), matching(body, "resolvedVersion", LABEL),
                evidence, root, parent, body.has("attempt") ? (int) number(body, "attempt", 1, Integer.MAX_VALUE) : null,
                optionalDigest(body, "packageFingerprint"), optionalId(body, "externalRevision"),
                optionalDigest(body, "complianceSnapshotDigest"), optionalId(body, "traceRef"), error, duration);
    }

    JsonNode read(HttpServletRequest request, int maxBytes) {
        requireJson(request, maxBytes);
        try {
            byte[] body = request.getInputStream().readNBytes(maxBytes + 1);
            if (body.length > maxBytes) {
                throw PAYLOAD_TOO_LARGE.failure();
            }
            String utf8 = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(body)).toString();
            JsonNode result = reader.readValue(utf8);
            if (result == null || !result.isObject()) {
                throw INVALID_INPUT.failure();
            }
            return result;
        } catch (IOException ex) {
            throw INVALID_INPUT.failure();
        }
    }

    static void requireJson(HttpServletRequest request, int maxBytes) {
        if (request.getContentLengthLong() > maxBytes) {
            throw PAYLOAD_TOO_LARGE.failure();
        }
        String contentEncoding = request.getHeader("Content-Encoding");
        if (request.getQueryString() != null || (contentEncoding != null && !"identity".equalsIgnoreCase(contentEncoding))) {
            throw INVALID_INPUT.failure();
        }
        try {
            String contentType = request.getContentType();
            if (contentType == null) {
                throw INVALID_INPUT.failure();
            }
            MediaType media = MediaType.parseMediaType(contentType);
            if (!"application".equals(media.getType()) || !"json".equals(media.getSubtype())
                    || (media.getCharset() != null && !StandardCharsets.UTF_8.equals(media.getCharset()))) {
                throw INVALID_INPUT.failure();
            }
        } catch (IllegalArgumentException ex) {
            throw INVALID_INPUT.failure();
        }
    }

    static VersionRef version(JsonNode value) {
        fields(value, Set.of("assetRef", "immutableVersionId"), Set.of());
        JsonNode asset = value.get("assetRef");
        fields(asset, Set.of("registryId", "assetType", "stableId"), Set.of());
        return new VersionRef(new AssetRef(id(asset, "registryId"),
                enumValue(asset, "assetType", RunEvent.AssetType.class), id(asset, "stableId")),
                id(value, "immutableVersionId"));
    }

    static void fields(JsonNode object, Set<String> required, Set<String> optional) {
        if (object == null || !object.isObject()) {
            throw INVALID_INPUT.failure();
        }
        var seen = new HashSet<String>();
        object.fields().forEachRemaining(field -> {
            if ((!required.contains(field.getKey()) && !optional.contains(field.getKey())) || field.getValue().isNull()) {
                throw INVALID_INPUT.failure();
            }
            seen.add(field.getKey());
        });
        if (!seen.containsAll(required)) {
            throw INVALID_INPUT.failure();
        }
    }

    static String id(JsonNode body, String field) {
        return matching(body, field, ID);
    }

    static String checkedId(String id) {
        if (!ID.matcher(id).matches() || SECRET.matcher(id).find()) {
            throw INVALID_INPUT.failure();
        }
        return id;
    }

    static boolean bool(JsonNode body, String field) {
        JsonNode value = body.path(field);
        if (!value.isBoolean()) {
            throw INVALID_INPUT.failure();
        }
        return value.booleanValue();
    }

    static <E extends Enum<E>> E enumValue(JsonNode body, String field, Class<E> type) {
        JsonNode value = body.path(field);
        if (value.isTextual()) {
            for (E option : type.getEnumConstants()) {
                if (option.name().toLowerCase(Locale.ROOT).equals(value.textValue())) {
                    return option;
                }
            }
        }
        throw INVALID_INPUT.failure();
    }

    static Instant instant(JsonNode body, String field) {
        String value = matching(body, field, RFC_3339);
        try {
            return OffsetDateTime.parse(value).toInstant();
        } catch (DateTimeParseException ex) {
            throw INVALID_INPUT.failure();
        }
    }

    private static String optionalId(JsonNode body, String field) {
        return body.has(field) ? id(body, field) : null;
    }

    private static String optionalDigest(JsonNode body, String field) {
        return body.has(field) ? matching(body, field, DIGEST) : null;
    }

    private static String matching(JsonNode body, String field, Pattern format) {
        JsonNode value = body.path(field);
        if (!value.isTextual() || value.textValue().length() > 128 || !format.matcher(value.textValue()).matches()
                || SECRET.matcher(value.textValue()).find()) {
            throw INVALID_INPUT.failure();
        }
        return value.textValue();
    }

    private static long number(JsonNode body, String field, long min, long max) {
        JsonNode value = body.path(field);
        if (!value.isIntegralNumber() || !value.canConvertToLong() || value.longValue() < min || value.longValue() > max) {
            throw INVALID_INPUT.failure();
        }
        return value.longValue();
    }
}
