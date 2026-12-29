package at.jku.dke.task_app.dfm.evaluation;

import at.jku.dke.dfm.core.models.ast.AbstractElement;
import at.jku.dke.dfm.core.models.ast.DfmNames;
import at.jku.dke.dfm.core.models.ast.DimensionElement;
import at.jku.dke.dfm.core.models.ast.FactElement;
import at.jku.dke.dfm.core.models.ast.Hierarchy;
import at.jku.dke.dfm.core.models.ast.Level;
import at.jku.dke.dfm.core.models.enums.ConnectionType;
import at.jku.dke.dfm.core.models.enums.LevelType;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static at.jku.dke.task_app.dfm.evaluation.DfmFragments.*;

final class DfmComparison {
    record Difference(AbstractElement owner, DfmExample type, String input, String solution,
                      Hierarchy inputChain, Hierarchy solutionChain) {
        Difference(AbstractElement owner, DfmExample type, String input, String solution) {
            this(owner, type, input, solution, null, null);
        }
    }

    private final Set<Difference> differences = new LinkedHashSet<>();

    static Map<String, AbstractElement> index(List<AbstractElement> model) {
        var elements = new LinkedHashMap<String, AbstractElement>();
        for (var element : model) {
            if (element instanceof FactElement fact) {
                elements.put("fact", fact);
                fact.getDimensions().forEach(d -> elements.put(key(d), d.getDefinition()));
            } else {
                elements.put(key(element), element);
            }
        }
        return elements;
    }

    static String key(AbstractElement element) {
        return element.getElementType() + ":" + DfmNames.key(element.getName());
    }

    Set<Difference> compare(List<AbstractElement> solution, List<AbstractElement> input,
                            List<AbstractElement> scope, boolean criterion, boolean partial) {
        var expected = index(solution);
        var actual = index(input);
        var selected = criterion ? index(scope) : expected;
        for (var entry : selected.entrySet()) {
            var target = expected.get(entry.getKey());
            var submitted = actual.remove(entry.getKey());
            if (target == null) {
                // A criterion is a selector, never a substitute for a missing solution fragment.
                continue;
            }
            if (submitted == null && target instanceof DimensionElement dimension) {
                var candidates = actual.entrySet().stream()
                    .filter(e -> !expected.containsKey(e.getKey()) && e.getValue() instanceof DimensionElement d
                        && sameBranches(dimension, d)).toList();
                if (candidates.size() == 1) {
                    var renamed = actual.remove(candidates.getFirst().getKey());
                    differences.add(new Difference(target, DfmExample.NAME, renamed.getName(), target.getName()));
                    continue;
                }
            }
            if (submitted == null) {
                differences.add(new Difference(target, kind(target, expected.values()), null,
                    declaration(target, entry.getValue())));
            } else if (target instanceof FactElement fact) {
                compareFact(fact, (FactElement) submitted, (FactElement) entry.getValue(), criterion);
            } else {
                compareChains(target, chains(submitted), chains(entry.getValue()), partial);
            }
        }
        if (!criterion) {
            actual.values().forEach(extra ->
                differences.add(new Difference(extra, DfmExample.SURPLUS, declaration(extra), null)));
        }
        return differences;
    }

    private static boolean sameBranches(DimensionElement expected, DimensionElement actual) {
        if (expected.getHierarchies().size() != actual.getHierarchies().size()) {
            return false;
        }
        var branches = new ArrayList<>(actual.getHierarchies());
        for (var chain : expected.getHierarchies()) {
            var head = chain.getHead();
            var match = branches.stream().filter(h -> {
                var other = h.getHead();
                if (!DfmNames.same(head.getName(), expected.getName())
                    || !DfmNames.same(other.getName(), actual.getName())) {
                    return head.structurallyEquals(other);
                }
                var next = head.getNextLevel();
                return next == null ? other.getNextLevel() == null : next.structurallyEquals(other.getNextLevel());
            }).findFirst();
            if (match.isEmpty()) {
                return false;
            }
            branches.remove(match.get());
        }
        return true;
    }

    private static DfmExample kind(AbstractElement element, Collection<AbstractElement> solution) {
        if (element instanceof FactElement) {
            return DfmExample.FACT;
        }
        if (element instanceof DimensionElement) {
            return DfmExample.DIMENSION;
        }
        // a hierarchy is explained by the way the solution refers to it
        for (var other : solution) {
            if (other instanceof FactElement) {
                continue;
            }
            for (var chain : chains(other)) {
                for (var level = chain.getHead(); level != null; level = level.getNextLevel()) {
                    if (level.getLevelType() == LevelType.CROSS && DfmNames.same(level.getName(), element.getName())) {
                        return DfmExample.CROSS;
                    }
                }
            }
        }
        return DfmExample.SHARED;
    }

    private void compareFact(FactElement expected, FactElement actual, FactElement scope, boolean criterion) {
        if (!DfmNames.same(expected.getName(), actual.getName())) {
            differences.add(new Difference(expected, DfmExample.NAME, actual.getName(), expected.getName()));
        }
        var remaining = fields(actual);
        var targetFields = fields(expected);
        var selectedFields = fields(scope);
        for (var field : targetFields) {
            if (criterion && selectedFields.stream().noneMatch(field::equals)) {
                continue;
            }
            String name = field.substring(field.lastIndexOf(' ') + 1);
            var match = remaining.stream().filter(f -> f.equals(name)
                || f.equals("{descriptive} " + name)).findFirst().orElse(null);
            remaining.remove(match);
            if (!field.equals(match)) {
                var type = field.startsWith("{") ? DfmExample.DESCRIPTIVE
                    : match == null ? DfmExample.FIELD : DfmExample.MEASURE;
                differences.add(new Difference(expected, type, match, field));
            }
        }
        for (var extra : remaining) {
            if (targetFields.stream().noneMatch(extra::equals)) {
                differences.add(new Difference(expected, DfmExample.SURPLUS, extra, null));
            }
        }

        var connections = new ArrayList<>(actual.getDimensions());
        var missing = new ArrayList<DimensionElement>();
        for (var dimension : expected.getDimensions()) {
            boolean relevant = !criterion || scope.getDimensions().stream().anyMatch(d ->
                DfmNames.same(d.getName(), dimension.getName()) && d.hasSameFactConnection(dimension));
            boolean found = connections.removeIf(d -> DfmNames.same(d.getName(), dimension.getName())
                && d.hasSameFactConnection(dimension));
            if (relevant && !found) {
                missing.add(dimension);
            }
        }
        for (var dimension : missing) {
            var match = connections.stream().filter(d -> DfmNames.same(d.getName(), dimension.getName()))
                .max(Comparator.comparing(dimension::hasSameFactConnectionLabel)).orElse(null);
            if (match == null) {
                if (actual.getDimensions().stream().anyMatch(d -> DfmNames.same(d.getName(), dimension.getName()))) {
                    differences.add(new Difference(expected, DfmExample.CONNECTION, null, connection(expected, dimension)));
                }
                continue;
            }
            connections.remove(match);
            String left = connection(actual, match);
            String right = connection(expected, dimension);
            if (!dimension.hasSameFactConnectionLabel(match)) {
                differences.add(new Difference(expected, DfmExample.FACT_ROLE, left, right));
            }
            if (dimension.isFactConnectionOptional() != match.isFactConnectionOptional()) {
                differences.add(new Difference(expected, DfmExample.FACT_OPTIONAL, left, right));
            }
            if (dimension.getFactConnectionType() != match.getFactConnectionType()) {
                differences.add(new Difference(expected, DfmExample.FACT_MULTIPLE, left, right));
            }
        }
        if (!criterion) {
            connections.stream().filter(d -> expected.getDimensions().stream()
                .anyMatch(e -> DfmNames.same(e.getName(), d.getName())))
                .forEach(d -> differences.add(new Difference(expected, DfmExample.SURPLUS, connection(actual, d), null)));
        }
    }

    private void compareChains(AbstractElement owner, List<Hierarchy> actual, List<Hierarchy> scope, boolean partial) {
        var remaining = new ArrayList<>(actual);
        var missing = new ArrayList<Hierarchy>();
        // Reserve all correct branches before pairing changed branches, including those outside a partial criterion.
        for (var target : chains(owner)) {
            if (!remaining.removeIf(target::structurallyEquals)
                && scope.stream().anyMatch(target::structurallyEquals)) {
                missing.add(target);
            }
        }
        // a partial solution may omit chains as long as it contains one of the criterion
        boolean omissionAllowed = partial && scope.stream()
            .anyMatch(wanted -> actual.stream().anyMatch(wanted::structurallyEquals));
        for (var target : missing) {
            var names = names(target);
            var match = remaining.stream()
                .max(Comparator.comparingLong(h -> names(h).stream().filter(names::contains).count())).orElse(null);
            remaining.remove(match);
            if (match != null) {
                for (var type : chainTypes(target, match)) {
                    differences.add(new Difference(owner, type, chain(match), chain(target), match, target));
                }
            } else if (!omissionAllowed) {
                differences.add(new Difference(owner, chainKind(target), null, chain(target), null, target));
            }
        }
        remaining.forEach(extra -> differences.add(new Difference(owner, DfmExample.SURPLUS, chain(extra), null, extra, null)));
    }

    private static List<String> names(Hierarchy hierarchy) {
        var names = new ArrayList<String>();
        for (var level = hierarchy.getHead(); level != null; level = level.getNextLevel()) {
            names.add(DfmNames.key(level.getName()));
        }
        return names;
    }

    private static DfmExample chainKind(Hierarchy hierarchy) {
        for (Level level = hierarchy.getHead(); level != null; level = level.getNextLevel()) {
            if (level.getLevelType() == LevelType.SHARED) return DfmExample.SHARED;
            if (level.getLevelType() == LevelType.CROSS) return DfmExample.CROSS;
            if (level.getLevelType() == LevelType.DESCRIPTIVE) return DfmExample.LEVEL_DESCRIPTIVE;
            if (level.getConnectionType() == ConnectionType.CONVERGENCE) {
                return DfmNames.same(level.getName(), level.getNextLevel().getName())
                    ? DfmExample.RECURSION : DfmExample.CONVERGENCE;
            }
        }
        return DfmExample.CHAIN;
    }

    private static Set<DfmExample> chainTypes(Hierarchy expected, Hierarchy actual) {
        var types = new LinkedHashSet<DfmExample>();
        var left = names(actual);
        var right = names(expected);
        if (!left.equals(right)) {
            var kind = chainKind(expected) != DfmExample.CHAIN ? chainKind(expected) : chainKind(actual);
            if (kind != DfmExample.CHAIN) {
                types.add(kind);
            } else {
                types.add(left.size() == right.size() && left.containsAll(right) ? DfmExample.ORDER : DfmExample.LEVEL);
            }
            return types;
        }
        var a = actual.getHead();
        for (var e = expected.getHead(); e != null; e = e.getNextLevel(), a = a.getNextLevel()) {
            if (a.isOptional() != e.isOptional() || a.isConnectionOptional() != e.isConnectionOptional()) {
                types.add(DfmExample.OPTIONAL);
            }
            if (!DfmNames.same(a.getConnectionLabel(), e.getConnectionLabel())) {
                types.add(DfmExample.ROLE);
            }
            if (a.getConnectionType() != e.getConnectionType()) {
                types.add(a.getConnectionType() == ConnectionType.CONVERGENCE
                    || e.getConnectionType() == ConnectionType.CONVERGENCE ? DfmExample.CONVERGENCE : DfmExample.MULTIPLE);
            }
            if (a.getLevelType() != e.getLevelType()) {
                types.add(e.getLevelType() == LevelType.LEVEL ? chainKind(actual) : chainKind(expected));
            }
        }
        return types;
    }
}
