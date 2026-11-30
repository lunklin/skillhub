package com.iflytek.skillhub.domain.governance;

import static com.iflytek.skillhub.domain.governance.CatalogAsset.*;

public interface CatalogDraftRepository {
    boolean insertAsset(Registration registration);

    boolean insertVersion(VersionRef ref, DraftContent content, String actorId);

    boolean updateVersion(VersionRef ref, DraftContent content, long expectedRevision);
}
