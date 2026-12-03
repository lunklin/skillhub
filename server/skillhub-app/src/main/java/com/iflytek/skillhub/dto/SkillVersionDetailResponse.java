package com.iflytek.skillhub.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;

public record SkillVersionDetailResponse(
        Long id,
        String version,
        String status,
        String changelog,
        int fileCount,
        long totalSize,
        Instant publishedAt,
        String parsedMetadataJson,
        String manifestJson,
        @JsonInclude(JsonInclude.Include.NON_NULL) Boolean downloadAvailable,
        ComplianceSnapshotResponse complianceSnapshot,
        // Present only for published GitHub-synced versions.
        GithubSkillSourceResponse githubSource
) {}
