package com.iflytek.skillhub.governance.catalog;

import static com.iflytek.skillhub.domain.governance.CatalogAsset.*;
import static com.iflytek.skillhub.domain.governance.CatalogVersionRelations.*;
import static com.iflytek.skillhub.governance.catalog.CatalogDtos.*;

import com.iflytek.skillhub.domain.governance.CatalogVersionRelationRepository;
import com.iflytek.skillhub.domain.governance.CatalogVersionRelations;
import com.iflytek.skillhub.domain.namespace.NamespaceMember;
import com.iflytek.skillhub.domain.namespace.NamespaceMemberRepository;
import com.iflytek.skillhub.domain.namespace.NamespaceStatus;
import com.iflytek.skillhub.domain.shared.exception.LocalizedDomainException;
import com.iflytek.skillhub.domain.suite.SkillSuiteQueryService;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

@Component
class CatalogRelationGraph {
    static final int MAX_DEPTH = 5;
    private static final int MAX_VISIBLE_NODES = 200;
    private static final int MAX_VISIBLE_EDGES = 2000;
    private static final int MAX_APPROVAL_NODES = 1024;
    private static final int MAX_APPROVAL_EDGES = 4096;
    static final String QUERY_LIMITS = "Returns up to " + MAX_VISIBLE_NODES
            + " visible versions across up to " + MAX_VISIBLE_EDGES + " visible edges. A truncated result is partial.";
    private static final String NOTICE = "Only dependencies you can view are shown.";

    private final CatalogQueryRepository query;
    private final CatalogVersionRelationRepository relations;
    private final NamespaceMemberRepository members;
    private final SkillSuiteQueryService suites;

    CatalogRelationGraph(CatalogQueryRepository query, CatalogVersionRelationRepository relations,
                         NamespaceMemberRepository members, SkillSuiteQueryService suites) {
        this.query = query;
        this.relations = relations;
        this.members = members;
        this.suites = suites;
    }

    List<Edge> visibleEdges(VersionRef origin, String actor) {
        return query.neighbors(origin, actor, false, 1, MAX_EDGES).stream()
                .flatMap(hit -> hit.edges().stream()).toList();
    }

    RelationPage visibleRelations(VersionRef origin, String actor, boolean reverse, int depth, int page, int size) {
        Map<VersionRef, RelatedVersion> visited = new LinkedHashMap<>();
        Map<VersionRef, List<Edge>> links = new HashMap<>();
        List<VersionRef> frontier = List.of(origin);
        boolean truncated = false;
        int remainingEdges = MAX_VISIBLE_EDGES;
        for (int hop = 1; !frontier.isEmpty() && hop <= depth + 1; hop++) {
            var next = new ArrayList<VersionRef>();
            for (VersionRef ref : frontier) {
                var neighbors = query.neighbors(ref, actor, reverse, hop, remainingEdges + 1);
                for (RelatedVersion hit : neighbors) {
                    if (remainingEdges-- == 0) {
                        truncated = true;
                        break;
                    }
                    VersionRef neighbor = hit.versionRef();
                    if (origin.equals(neighbor)) {
                        continue;
                    }
                    RelatedVersion first = visited.get(neighbor);
                    if (first == null) {
                        if (hop > depth || visited.size() == MAX_VISIBLE_NODES) {
                            truncated = true;
                            continue;
                        }
                        visited.put(neighbor, hit);
                        links.put(neighbor, new ArrayList<>());
                        next.add(neighbor);
                        first = hit;
                    }
                    if (hop == first.depth()) {
                        links.get(neighbor).addAll(hit.edges());
                    }
                }
                if (remainingEdges < 0) {
                    break;
                }
            }
            if (remainingEdges < 0) {
                break;
            }
            frontier = next;
        }
        var items = visited.values().stream().skip((long) page * size).limit(size)
                .map(hit -> new RelatedVersion(hit.versionRef(), hit.resolvedVersion(), hit.namespace(), hit.name(),
                        hit.ownerId(), hit.depth(), List.copyOf(links.get(hit.versionRef())))).toList();
        return new RelationPage(items, visited.size(), page, size, truncated, NOTICE);
    }

    void validateApproval(VersionRef candidate, List<Edge> edges, String actor, BiPredicate<Asset, Draft> verifiesSource) {
        requireAcyclicExecution(candidate, edges);
        var required = new ArrayDeque<VersionRef>();
        addRequired(edges, required);
        var visited = new HashSet<VersionRef>();
        var nativeSuites = new ArrayList<AssetVersion>();
        int edgeCount = required.size();
        while (!required.isEmpty()) {
            VersionRef ref = required.remove();
            if (!visited.add(ref)) {
                continue;
            }
            if (ref.equals(candidate) || visited.size() > MAX_APPROVAL_NODES || edgeCount > MAX_APPROVAL_EDGES) {
                throw CatalogException.conflict();
            }
            var asset = query.asset(ref.assetRef(), actor).orElseThrow(CatalogException::conflict);
            if (query.version(asset, actor, ref.immutableVersionId()).isEmpty()
                    || !query.lockApprovalTarget(asset, ref, actor)) {
                throw CatalogException.conflict();
            }
            asset = query.asset(ref.assetRef(), actor).orElseThrow(CatalogException::conflict);
            var version = query.version(asset, actor, ref.immutableVersionId()).orElseThrow(CatalogException::conflict);
            List<Edge> dependencies;
            if (asset.sourceMode() == SourceMode.native_registry) {
                if (!"PUBLISHED".equals(version.nativeState())) {
                    throw CatalogException.conflict();
                }
                if (ref.assetRef().assetType() == Type.skill) {
                    if (!query.installableSkill(ref)) {
                        throw CatalogException.conflict();
                    }
                    continue;
                }
                nativeSuites.add(new AssetVersion(asset, version));
                dependencies = query.nativeSuiteEdges(ref);
            } else {
                if (version.governanceState() != State.approved || !verifiesSource.test(asset, version)) {
                    throw CatalogException.conflict();
                }
                dependencies = relations.outgoing(ref);
            }
            edgeCount += dependencies.size();
            addRequired(dependencies, required);
        }
        for (AssetVersion suite : nativeSuites) {
            requireAvailableSuite(suite, actor);
        }
    }

    private void addRequired(List<Edge> edges, ArrayDeque<VersionRef> queue) {
        for (Edge edge : edges) {
            if (edge.required()) {
                queue.add(edge.to());
            }
        }
    }

    private void requireAcyclicExecution(VersionRef candidate, List<Edge> candidateEdges) {
        // Only governed versions can reach a Workflow, Agent or Tool. Native Suites have
        // authoritative outgoing edges to native Skills, which cannot complete an execution cycle.
        var pending = new ArrayDeque<VersionRef>();
        pending.add(candidate);
        var graph = new LinkedHashMap<VersionRef, List<VersionRef>>();
        int edgeCount = 0;
        while (!pending.isEmpty()) {
            VersionRef ref = pending.remove();
            if (graph.containsKey(ref)) {
                continue;
            }
            var edges = ref.equals(candidate) ? candidateEdges : relations.approvedExecutionEdges(ref);
            List<VersionRef> targets = edges.stream().filter(edge -> edge.kind().executes()).map(Edge::to).toList();
            graph.put(ref, targets);
            pending.addAll(targets);
            edgeCount += targets.size();
            if (graph.size() > MAX_APPROVAL_NODES || edgeCount > MAX_APPROVAL_EDGES) {
                throw CatalogException.conflict();
            }
        }
        if (!CatalogVersionRelations.acyclic(graph)) {
            throw CatalogException.conflict();
        }
    }

    private void requireAvailableSuite(AssetVersion target, String actor) {
        var asset = target.asset();
        var roles = members.findByUserId(actor).stream()
                .collect(Collectors.toMap(NamespaceMember::getNamespaceId, NamespaceMember::getRole));
        try {
            long versionId = Long.parseLong(target.version().versionRef().immutableVersionId());
            var exact = suites.getDetailByVersionId(asset.namespace(), asset.nativeLocation().slug(),
                    versionId, actor, roles, Set.of());
            if (exact == null || !exact.available() || exact.namespace().getStatus() != NamespaceStatus.ACTIVE
                    || !asset.assetRef().stableId().equals(exact.suite().getId().toString())) {
                throw CatalogException.conflict();
            }
        } catch (LocalizedDomainException | NumberFormatException unavailable) {
            throw CatalogException.conflict();
        }
    }

    private record AssetVersion(Asset asset, Draft version) {}
}
