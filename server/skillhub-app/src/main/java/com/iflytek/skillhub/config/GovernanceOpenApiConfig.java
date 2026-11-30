package com.iflytek.skillhub.config;

import io.swagger.v3.oas.models.media.Schema;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.ArrayList;
import java.util.List;

/** Describes required and nullable properties of the v1 governance wire records. */
@Configuration(proxyBeanMethods = false)
class GovernanceOpenApiConfig {
    @Bean
    OpenApiCustomizer governanceRecords() {
        return openApi -> {
            var schemas = openApi.getComponents().getSchemas();
            if (!schemas.containsKey("RunEvent") || !schemas.containsKey("ApiResponsePageAsset")) {
                return;
            }
            for (String name : List.of("AssetRef", "VersionRef", "Descriptor", "Capabilities", "DraftResult",
                    "PageAsset", "PageDraft", "Receipt", "Listing", "SourceSummary")) {
                response(schemas.get(name));
            }
            response(schemas.get("Asset"), "businessCategory", "creatorId", "ownerId", "risk",
                    "approvedVersionRef", "nativeLocation", "externalAssetId");
            response(schemas.get("Draft"), "nativeState", "descriptor", "revision");
            response(schemas.get("NativeLocation"), "version");
            response(schemas.get("SourceHealth"), "observedRevision", "checkedAt");
            response(schemas.get("SourceSnapshot"), "externalRevision", "packageFingerprint", "complianceSnapshotDigest");
            response(schemas.get("Summary"), "pendingDependencies");
            response(schemas.get("Details"), "credential", "coverageRate", "clientQueueDepth");
            response(schemas.get("CredentialState"), "revokedAt");
            response(schemas.get("IssuedCredential"));
            schemas.get("RunEvent").setRequired(List.of("schemaVersion", "eventId", "runId", "sequence", "eventType",
                    "occurredAt", "adapterVersion", "versionRef", "namespace", "resolvedVersion", "evidence"));
            schemas.get("RunEvent").setAdditionalProperties(false);
            schemas.get("RegisterRequest").setRequired(List.of("assetType", "namespace", "name", "risk",
                    "visibility", "sourceMode", "version"));
            schemas.get("VersionRequest").setRequired(List.of("resolvedVersion"));
            schemas.get("DescriptorRequest").setRequired(List.of("description"));
            schemas.get("EditRequest").setRequired(List.of("expectedRevision", "version"));
            Schema<?> registration = schemas.get("Registration");
            registration.setRequired(List.of("sourceId", "namespace", "classification", "maxEvidence", "supportsPause", "versions"));
            registration.getProperties().get("versions").setMinItems(1);
            registration.getProperties().get("versions").setMaxItems(64);
            schemas.get("EnableRequest").setRequired(List.of("enabled"));
            schemas.get("IssueRequest").setRequired(List.of("expiresAt"));
        };
    }

    @SuppressWarnings("rawtypes")
    private static void response(Schema<?> schema, String... nullable) {
        var properties = schema.getProperties();
        schema.setRequired(new ArrayList<>(properties.keySet()));
        for (String name : nullable) {
            Schema property = properties.get(name);
            if (property.get$ref() != null) {
                property.addAllOfItem(new Schema<>().$ref(property.get$ref()));
                property.set$ref(null);
            }
            property.setNullable(true);
        }
    }
}
