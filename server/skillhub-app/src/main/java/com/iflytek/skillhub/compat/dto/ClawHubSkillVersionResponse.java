package com.iflytek.skillhub.compat.dto;

import java.util.List;

public record ClawHubSkillVersionResponse(VersionInfo version, SkillInfo skill) {
    public record VersionInfo(String version, long createdAt, String changelog, List<FileInfo> files) {}
    public record SkillInfo(String slug, String displayName) {}
    public record FileInfo(String path, long size, String sha256, String contentType) {}
}
