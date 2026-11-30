package com.iflytek.skillhub.domain.governance;

import static com.iflytek.skillhub.domain.governance.CatalogAsset.*;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonValue;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Fixed version edges and the structure of Hub-owned Workflow and Contract definitions. */
public final class CatalogVersionRelations {
    public static final int MAX_EDGES = 200;
    public static final int MAX_STEPS = 100;
    private static final Set<Type> EXECUTORS = Set.of(Type.workflow, Type.skill, Type.agent, Type.tool);
    private static final Set<Type> INVOKERS = Set.of(Type.workflow, Type.skill, Type.agent);
    private static final Set<Type> EXECUTABLE = Set.of(Type.workflow, Type.skill, Type.suite, Type.agent, Type.tool);

    private CatalogVersionRelations() {}

    public enum Kind {
        entry, invokes, member, requires, implements_, consumes, produces, uses_tool, references;

        public boolean executes() {
            return this == entry || this == invokes || this == requires || this == uses_tool;
        }

        @JsonValue
        public String wireValue() {
            return this == implements_ ? "implements" : name();
        }

        @JsonCreator
        public static Kind fromWire(String value) {
            if ("implements".equals(value)) {
                return implements_;
            }
            if ("implements_".equals(value)) {
                throw new IllegalArgumentException("Unknown edge kind");
            }
            return valueOf(value);
        }
    }

    public enum Decision {
        // "return" is a Java keyword.
        @JsonProperty("return")
        RETURN(State.pending, State.draft),
        @JsonProperty("approve")
        APPROVE(State.pending, State.approved),
        @JsonProperty("disable")
        DISABLE(State.approved, State.disabled),
        @JsonProperty("archive")
        ARCHIVE(State.disabled, State.archived);

        private final State from;
        private final State to;

        Decision(State from, State to) {
            this.from = from;
            this.to = to;
        }

        public State from() { return from; }
        public State to() { return to; }
    }

    public record Edge(VersionRef from, VersionRef to, Kind kind, boolean required,
                       String role, String stepId, String displaySnapshot) {}

    public record Workflow(String goal, String ownerId, String trigger, String entryStepId, List<Step> steps)
            implements StrictDefinition {}

    public record Step(String stepId, String type, List<String> dependsOn, Boolean humanConfirmation,
                       String errorHandoff) implements StrictDefinition {}

    public record Contract(String purpose, String input, String output, String acceptance, String handoff)
            implements StrictDefinition {}

    interface StrictDefinition {
        @JsonAnySetter
        default void rejectUnknown(String name, Object value) {
            throw new IllegalArgumentException("Unknown catalog field");
        }
    }

    public static boolean allows(Type from, Type to, Kind kind, boolean required) {
        return switch (kind) {
            case entry -> required && ((from == Type.workflow && (to == Type.workflow || to == Type.skill))
                    || (from == Type.suite && to == Type.skill));
            case invokes -> INVOKERS.contains(from) && INVOKERS.contains(to);
            case member -> from == Type.suite && to == Type.skill;
            case requires -> required && EXECUTORS.contains(from) && EXECUTABLE.contains(to);
            case implements_, produces -> EXECUTORS.contains(from) && to == Type.contract;
            case consumes -> EXECUTORS.contains(from)
                    && (to == Type.contract || to == Type.knowledge || to == Type.prompt_rules);
            case uses_tool -> INVOKERS.contains(from) && to == Type.tool;
            case references -> !required;
        };
    }

    public static <T> boolean acyclic(Map<T, List<T>> graph) {
        Map<T, Integer> incoming = new HashMap<>();
        graph.forEach((ref, targets) -> {
            incoming.putIfAbsent(ref, 0);
            for (T target : targets) {
                incoming.merge(target, 1, Integer::sum);
            }
        });
        var roots = new ArrayDeque<T>();
        incoming.forEach((ref, count) -> {
            if (count == 0) {
                roots.add(ref);
            }
        });
        int visited = 0;
        while (!roots.isEmpty()) {
            visited++;
            for (T target : graph.getOrDefault(roots.remove(), List.of())) {
                if (incoming.merge(target, -1, Integer::sum) == 0) {
                    roots.add(target);
                }
            }
        }
        return visited == incoming.size();
    }

    public static boolean validWorkflow(Workflow workflow, List<Edge> edges) {
        Map<String, Step> steps = new HashMap<>();
        Map<String, List<String>> predecessors = new HashMap<>();
        for (Step step : workflow.steps()) {
            if (steps.putIfAbsent(step.stepId(), step) != null) {
                return false;
            }
            predecessors.put(step.stepId(), step.dependsOn());
        }
        Step entry = steps.get(workflow.entryStepId());
        if (entry == null || !entry.dependsOn().isEmpty()) {
            return false;
        }
        for (List<String> dependencies : predecessors.values()) {
            if (!steps.keySet().containsAll(dependencies) || new HashSet<>(dependencies).size() != dependencies.size()) {
                return false;
            }
        }
        long entries = 0;
        for (Edge edge : edges) {
            if (edge.stepId() != null && !steps.containsKey(edge.stepId())) {
                return false;
            }
            if (edge.kind() == Kind.entry) {
                if (!Objects.equals(workflow.entryStepId(), edge.stepId())) {
                    return false;
                }
                entries++;
            }
        }
        return entries == 1 && acyclic(predecessors);
    }
}
