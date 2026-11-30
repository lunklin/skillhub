package com.iflytek.skillhub.domain.governance;

import static com.iflytek.skillhub.domain.governance.CatalogAsset.*;
import static com.iflytek.skillhub.domain.governance.CatalogVersionRelations.*;

import java.util.List;

public interface CatalogVersionRelationRepository {
    void lockExecutionGraph();

    List<Edge> outgoing(VersionRef ref);

    /** Only execution edges whose source version has been approved. */
    List<Edge> approvedExecutionEdges(VersionRef ref);

    void replaceEdges(VersionRef ref, List<Edge> edges);

    boolean transition(VersionRef ref, long expectedRevision, State from, State to);

    void setApproval(VersionRef ref);

    void clearApproval(VersionRef ref);
}
