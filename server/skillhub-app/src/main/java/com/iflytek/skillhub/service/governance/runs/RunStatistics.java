package com.iflytek.skillhub.service.governance.runs;

import com.iflytek.skillhub.domain.governance.CatalogAsset.VersionRef;
import com.iflytek.skillhub.domain.governance.ingest.RunEvent.Evidence;
import com.iflytek.skillhub.domain.governance.ingest.RunProjection.State;
import com.iflytek.skillhub.dto.GovernanceRunReadDtos.*;

import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

final class RunStatistics {
    private static final int MIN_PEOPLE_PER_CELL = 5;

    private final Map<State, Long> states = new EnumMap<>(State.class);
    private final Map<Evidence, Long> evidence = new EnumMap<>(Evidence.class);
    private final Map<String, Long> sources = new TreeMap<>();
    private final Map<VersionRef, Long> versions = new HashMap<>();
    private final Set<String> people = new HashSet<>();
    private final Set<String> services = new HashSet<>();
    private final Map<Cell, Set<String>> cells = new HashMap<>();
    private final boolean aggregate;
    private boolean hasNonPerson;
    private long total;
    private long work;
    private long assetRuns;
    private long unknownActors;
    private long successes;
    private long failures;

    RunStatistics(boolean aggregate) {
        this.aggregate = aggregate;
    }

    void add(RunReadQueryRepository.RunRow row) {
        total++;
        states.merge(row.state(), 1L, Long::sum);
        evidence.merge(row.evidence(), 1L, Long::sum);
        if (aggregate) {
            addDisclosureCell(row);
        } else {
            sources.merge(row.ref().sourceId(), 1L, Long::sum);
        }
        if (row.workEligible()) {
            work++;
        }
        if (row.assetEligible()) {
            assetRuns++;
            if (!aggregate) {
                versions.merge(row.version(), 1L, Long::sum);
            }
            switch (row.actor().kind()) {
                case "person" -> people.add(row.actor().id());
                case "service" -> services.add(row.actor().id());
                default -> unknownActors++;
            }
            if (row.evidence() == Evidence.RUNTIME_OBSERVED) {
                if (row.state() == State.SUCCEEDED) {
                    successes++;
                } else if (row.state() == State.FAILED) {
                    failures++;
                }
            }
        }
    }

    private void addDisclosureCell(RunReadQueryRepository.RunRow row) {
        if ("person".equals(row.actor().kind())) {
            var cell = new Cell(row.state(), row.evidence(), row.workEligible(), row.assetEligible());
            var actors = cells.computeIfAbsent(cell, ignored -> new HashSet<>());
            if (actors.size() < MIN_PEOPLE_PER_CELL) {
                actors.add(row.actor().id());
            }
        } else {
            hasNonPerson = true;
        }
    }

    RunSummary summary(RunReadFilter.Window window, String sourceStatus) {
        if (aggregate && (cells.isEmpty() || hasNonPerson
                || cells.values().stream().anyMatch(actors -> actors.size() < MIN_PEOPLE_PER_CELL))) {
            return new RunSummary(window.from(), window.to(), "suppressed", null, null, null, null, null,
                    Map.of(), Map.of(), null, Map.of(), List.of(), new RunCoverage("unknown", null, null, null));
        }
        long denominator = successes + failures;
        Double rate = denominator == 0 ? null : (double) successes / denominator;
        var versionCounts = versions.entrySet().stream().sorted(Map.Entry.comparingByKey(
                        Comparator.comparing((VersionRef ref) -> ref.assetRef().assetType().name())
                                .thenComparing(ref -> ref.assetRef().stableId()).thenComparing(VersionRef::immutableVersionId)))
                .map(entry -> new VersionCount(entry.getKey(), entry.getValue())).toList();
        return new RunSummary(window.from(), window.to(), aggregate ? "aggregate" : "detail", total, work,
                assetRuns, denominator, rate, buckets(State.values(), states), buckets(Evidence.values(), evidence),
                aggregate ? null : new ActorCounts(people.size(), services.size(), unknownActors),
                sources, versionCounts, new RunCoverage(sourceStatus, null, null, null));
    }

    boolean hasRuns() {
        return total != 0;
    }

    private static <E extends Enum<E>> Map<String, Long> buckets(E[] keys, Map<E, Long> counts) {
        Map<String, Long> buckets = new LinkedHashMap<>();
        for (E key : keys) {
            buckets.put(key.name().toLowerCase(Locale.ROOT), counts.getOrDefault(key, 0L));
        }
        return buckets;
    }

    private record Cell(State state, Evidence evidence, boolean workEligible, boolean assetEligible) {}
}
