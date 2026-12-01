package com.iflytek.skillhub.config;

import static com.iflytek.skillhub.domain.governance.CatalogVersionRelations.MAX_EDGES;
import static com.iflytek.skillhub.domain.governance.CatalogVersionRelations.MAX_STEPS;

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
            for (String name : List.of("AssetRef", "VersionRef", "Capabilities", "DraftResult", "VersionDiff", "RelationPage",
                    "PageAsset", "PageDraft", "Receipt", "Listing", "SourceSummary")) {
                response(schemas.get(name));
            }
            response(schemas.get("Asset"), "businessCategory", "creatorId", "ownerId", "risk",
                    "approvedVersionRef", "nativeLocation", "externalAssetId");
            response(schemas.get("Draft"), "nativeState", "descriptor", "revision");
            response(schemas.get("Descriptor"), "workflow", "contract");
            response(schemas.get("Edge"), "stepId", "displaySnapshot");
            response(schemas.get("ReviewResult"), "approvedVersionRef");
            response(schemas.get("RelatedVersion"), "ownerId");
            schemas.get("SubmitRequest").setRequired(List.of("expectedRevision"));
            schemas.get("ReviewRequest").setRequired(List.of("expectedRevision", "decision"));
            schemas.get("EdgeRequest").setRequired(List.of("to", "kind", "required", "role"));
            Schema<?> workflow = schemas.get("Workflow");
            workflow.setRequired(List.of("goal", "ownerId", "trigger", "entryStepId", "steps"));
            workflow.getProperties().get("steps").setMaxItems(MAX_STEPS);
            Schema<?> step = schemas.get("Step");
            step.setRequired(List.of("stepId", "type", "dependsOn", "humanConfirmation", "errorHandoff"));
            step.getProperties().get("dependsOn").setMaxItems(MAX_STEPS);
            schemas.get("Contract").setRequired(List.of("purpose", "input", "output", "acceptance", "handoff"));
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
            Schema<?> versionRequest = schemas.get("VersionRequest");
            versionRequest.setRequired(List.of("resolvedVersion"));
            versionRequest.getProperties().get("edges").setMaxItems(MAX_EDGES);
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
