package at.jku.dke.task_app.dfm.evaluation;

import at.jku.dke.dfm.core.models.ast.AbstractElement;
import at.jku.dke.dfm.core.models.ast.DfmNames;
import at.jku.dke.dfm.core.models.ast.FactElement;
import at.jku.dke.dfm.core.models.ast.Hierarchy;
import at.jku.dke.dfm.core.models.ast.HierarchyDefinitionElement;
import at.jku.dke.dfm.core.models.enums.ConnectionType;
import at.jku.dke.dfm.core.models.enums.LevelType;
import at.jku.dke.task_app.dfm.evaluation.DfmComparison.Difference;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** One level-3 comparison, possibly spanning several paths to the same target. */
final class DfmContext {
    // Convergences are local to a declaration; references use the global hierarchy namespace.
    private record Target(AbstractElement owner, String name) {}
    private record Incoming(Target target, String source, LevelType type) {}

    private final Set<AbstractElement> owners = new LinkedHashSet<>();
    private final Set<String> inputs = new LinkedHashSet<>();
    private final Set<String> solutions = new LinkedHashSet<>();

    Set<AbstractElement> owners() {
        return owners;
    }

    String input() {
        return inputs.isEmpty() ? null : String.join("\n", inputs);
    }

    String solution() {
        return solutions.isEmpty() ? null : String.join("\n", solutions);
    }

    static List<DfmContext> group(Set<Difference> differences, List<AbstractElement> solution, List<AbstractElement> scope,
                                  List<AbstractElement> actual) {
        var result = new ArrayList<DfmContext>();
        var pending = new ArrayList<>(differences);
        var selected = DfmComparison.index(scope);
        var expected = DfmComparison.index(solution);
        var submitted = DfmComparison.index(actual);
        while (!pending.isEmpty()) {
            var first = pending.removeFirst();
            var context = new DfmContext();
            context.add(first);
            result.add(context);
            var related = targets(first);
            if (related.isEmpty()) continue;

            // A changed path can connect two groups, e.g. when a reference was redirected.
            boolean expanded;
            do {
                expanded = false;
                var iterator = pending.iterator();
                while (iterator.hasNext()) {
                    var next = iterator.next();
                    var links = targets(next);
                    if (links.stream().anyMatch(related::contains)) {
                        context.add(next);
                        expanded |= related.addAll(links);
                        iterator.remove();
                    }
                }
            } while (expanded);

            var needsPartner = new LinkedHashSet<>(related);
            if (context.solutions.size() > 1 && context.inputs.size() > 1) continue;
            for (var entry : selected.entrySet()) {
                var selector = entry.getValue();
                var owner = expected.get(entry.getKey());
                var input = submitted.get(entry.getKey());
                if (owner == null || selector instanceof FactElement || input == null) continue;
                for (var chain : DfmFragments.chains(owner)) {
                    var links = incoming(owner, chain).stream().map(Incoming::target).filter(needsPartner::contains).toList();
                    if (links.isEmpty() || DfmFragments.chains(selector).stream().noneMatch(chain::structurallyEquals)) {
                        continue;
                    }
                    var matching = DfmFragments.chains(input).stream().filter(chain::structurallyEquals).findFirst();
                    if (matching.isPresent()) {
                        context.owners.add(owner);
                        var through = links.getLast().owner() == null ? null : links.getLast().name();
                        context.inputs.add(DfmFragments.chain(matching.get(), through));
                        context.solutions.add(DfmFragments.chain(chain, through));
                        needsPartner.removeAll(links);
                    }
                }
            }
        }
        return result;
    }

    private void add(Difference difference) {
        owners.add(difference.owner());
        if (difference.input() != null) inputs.add(difference.input());
        if (difference.solution() != null) solutions.add(difference.solution());
    }

    private static Set<Target> targets(Difference difference) {
        var owner = difference.owner();
        var expected = incoming(owner, difference.solutionChain());
        var actual = incoming(owner, difference.inputChain());
        var unchanged = new LinkedHashSet<>(expected);
        unchanged.retainAll(actual);
        expected.addAll(actual);
        expected.removeAll(unchanged);
        var targets = new LinkedHashSet<Target>();
        expected.forEach(edge -> targets.add(edge.target()));
        if (owner instanceof HierarchyDefinitionElement && difference.solutionChain() == null
            && difference.inputChain() == null) {
            targets.add(new Target(null, DfmNames.key(owner.getName())));
        }
        return targets;
    }

    private static Set<Incoming> incoming(AbstractElement owner, Hierarchy chain) {
        var result = new LinkedHashSet<Incoming>();
        if (chain == null) return result;
        String previous = null;
        for (var level = chain.getHead(); level != null; level = level.getNextLevel()) {
            var name = DfmNames.key(level.getName());
            if (level.getLevelType().isReference()) {
                result.add(new Incoming(new Target(null, name), previous, level.getLevelType()));
            }
            var next = level.getNextLevel();
            if (level.getConnectionType() == ConnectionType.CONVERGENCE && next != null
                && !DfmNames.same(level.getName(), next.getName())) {
                result.add(new Incoming(new Target(owner, DfmNames.key(next.getName())), name, next.getLevelType()));
            }
            previous = name;
        }
        return result;
    }
}
