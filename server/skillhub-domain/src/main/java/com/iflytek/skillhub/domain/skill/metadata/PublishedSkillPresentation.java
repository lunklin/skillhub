package com.iflytek.skillhub.domain.skill.metadata;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.iflytek.skillhub.domain.skill.Skill;
import com.iflytek.skillhub.domain.skill.SkillVersion;

public final class PublishedSkillPresentation {
    private PublishedSkillPresentation() {}

    public static void apply(Skill skill, SkillVersion version, ObjectMapper objectMapper) {
        String snapshot = version.getParsedMetadataJson();
        if (snapshot == null || snapshot.isBlank()) {
            return;
        }
        try {
            SkillMetadata metadata = objectMapper.readValue(snapshot, SkillMetadata.class);
            skill.setDisplayName(metadata.displayName());
            skill.setSummary(metadata.shortDescription());
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to deserialize skill metadata", e);
        }
    }
}
