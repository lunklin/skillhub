package com.iflytek.skillhub.governance.catalog;

import com.iflytek.skillhub.domain.governance.CatalogAsset.SourceSnapshot;
import com.iflytek.skillhub.domain.skill.SkillFileRepository;
import com.iflytek.skillhub.domain.skill.SkillFingerprint;
import com.iflytek.skillhub.domain.skill.SkillVersionRepository;
import com.iflytek.skillhub.service.ComplianceSnapshotProjectionService;
import org.springframework.stereotype.Component;

/** Only exposes distinct, authoritative digests for a Skill version already checked by the caller. */
@Component
class CatalogNativeSkillSnapshot {
    private final SkillFileRepository files;
    private final SkillVersionRepository versions;
    private final ComplianceSnapshotProjectionService compliance;

    CatalogNativeSkillSnapshot(SkillFileRepository files, SkillVersionRepository versions,
                               ComplianceSnapshotProjectionService compliance) {
        this.files = files;
        this.versions = versions;
        this.compliance = compliance;
    }

    SourceSnapshot load(long versionId) {
        var fileHashes = files.findByVersionId(versionId).stream()
                .map(file -> new SkillFingerprint.FileHash(file.getFilePath(), file.getSha256())).toList();
        String fingerprint = fileHashes.isEmpty() ? null : SkillFingerprint.compute(fileHashes);
        String digest = versions.findById(versionId)
                .map(version -> compliance.fromParsedMetadataJson(version.getParsedMetadataJson()))
                .map(snapshot -> snapshot.digest()).orElse(null);
        return new SourceSnapshot(null, fingerprint, digest);
    }
}
