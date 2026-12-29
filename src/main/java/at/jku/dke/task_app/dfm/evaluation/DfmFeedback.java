package at.jku.dke.task_app.dfm.evaluation;

import at.jku.dke.dfm.core.models.ast.AbstractElement;
import at.jku.dke.dfm.core.models.ast.DfmNames;
import at.jku.dke.dfm.core.models.ast.DimensionElement;
import at.jku.dke.dfm.core.models.ast.FactElement;
import at.jku.dke.dfm.core.parser.DfmParseException;
import org.springframework.context.MessageSource;
import org.springframework.web.util.HtmlUtils;

import java.util.Collection;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.StringJoiner;
import java.util.stream.Collectors;

final class DfmFeedback {
    private final MessageSource messages;
    private final Locale locale;
    private final int level;
    private final List<AbstractElement> solution;

    DfmFeedback(MessageSource messages, Locale locale, int level, List<AbstractElement> solution) {
        this.messages = messages;
        this.locale = locale;
        this.level = level;
        this.solution = solution;
    }

    /**
     * Compares the submission with the solution.
     *
     * @param scope    The elements to compare.
     * @param selected All elements of the criterion, or the solution if the whole model is compared.
     */
    String compare(List<AbstractElement> actual, List<AbstractElement> scope, List<AbstractElement> selected,
                   boolean criterion, boolean partial) {
        if (level != 2 && level != 3) {
            return "";
        }
        var blocks = new LinkedHashSet<String>();
        var differences = new DfmComparison().compare(solution, actual, scope, criterion, partial);
        var hints = hints(differences);
        details(blocks, differences, actual, scope, selected, criterion);
        return String.join("", blocks) + hints;
    }

    /** Compares the whole submission with the whole solution. */
    String model(List<AbstractElement> actual) {
        if (level != 2 && level != 3) {
            return "";
        }
        return block(text("dfm.model"), DfmFragments.model(actual), DfmFragments.model(solution))
            + hints(new DfmComparison().compare(solution, actual, solution, false, false));
    }

    /** Compares only the fact-dimension connections of the criterion with those of the submission. */
    String connections(List<AbstractElement> actual, FactElement expected) {
        if (level != 2 && level != 3) {
            return "";
        }
        var types = EnumSet.of(DfmExample.FACT, DfmExample.NAME, DfmExample.CONNECTION, DfmExample.FACT_ROLE,
            DfmExample.FACT_OPTIONAL, DfmExample.FACT_MULTIPLE);
        var hints = hints(new DfmComparison().compare(solution, actual, List.of(expected), true, false).stream()
            .filter(difference -> difference.owner() instanceof FactElement && types.contains(difference.type()))
            .toList());
        if (level == 2 && hints.isEmpty()) {
            hints = example(DfmExample.CONNECTION);
        }
        var names = expected.getDimensions().stream().map(AbstractElement::getName).distinct().toList();
        String input = null;
        if (DfmComparison.index(actual).get("fact") instanceof FactElement fact) {
            var lines = fact.getDimensions().stream()
                .filter(d -> names.stream().anyMatch(name -> DfmNames.same(name, d.getName())))
                .map(d -> DfmFragments.connection(fact, d)).collect(Collectors.joining("\n"));
            input = lines.isEmpty() ? null : lines;
        }
        var heading = text("dfm.connection") + ": &#39;" + HtmlUtils.htmlEscape(expected.getName() + " - "
            + String.join(", ", names)) + "&#39;";
        return block(heading, input, expected.getDimensions().stream()
            .map(d -> DfmFragments.connection(expected, d)).collect(Collectors.joining("\n"))) + hints;
    }

    // level 2 explains each kind of mistake once instead of showing the solution
    private String hints(Collection<DfmComparison.Difference> differences) {
        if (level != 2) {
            return "";
        }
        var hints = new LinkedHashSet<String>();
        differences.forEach(difference -> hints.add(example(difference.type())));
        return String.join("", hints);
    }

    // facts, dimensions and hierarchies are shown completely; without criteria, additional dimensions are listed with
    // the first dimension
    private void details(Set<String> blocks, Set<DfmComparison.Difference> differences, List<AbstractElement> actual,
                         List<AbstractElement> scope, List<AbstractElement> selected, boolean criterion) {
        var expected = DfmComparison.index(solution);
        var wanted = DfmComparison.index(selected);
        var submitted = DfmComparison.index(actual);
        var anchor = criterion ? null : expected.values().stream().filter(DimensionElement.class::isInstance).findFirst()
            .filter(dimension -> wanted.containsKey(DfmComparison.key(dimension))).orElse(null);
        var additions = new DfmComparison().compare(solution, actual, solution, false, false).stream()
            .map(DfmComparison.Difference::owner)
            .filter(owner -> owner instanceof DimensionElement && !expected.containsKey(DfmComparison.key(owner)))
            .toList();
        if (!expected.values().stream().anyMatch(DimensionElement.class::isInstance)) {
            additions = List.of();
        } else {
            differences.removeIf(difference -> difference.owner() instanceof DimensionElement
                && !expected.containsKey(DfmComparison.key(difference.owner())));
        }
        var added = additions.stream().map(DfmFragments::block).collect(Collectors.joining("\n"));
        boolean shown = false;
        for (var context : DfmContext.group(differences, solution, scope, actual)) {
            var heading = String.join(" · ", context.owners().stream().map(this::heading).toList());
            var input = context.input();
            var wantedSolution = context.solution();
            // a renamed dimension is reported by its names only
            boolean renamed = input != null && context.owners().size() == 1 && context.owners().stream()
                .anyMatch(owner -> owner instanceof DimensionElement
                    && !submitted.containsKey(DfmComparison.key(owner)));
            if (context.owners().stream().anyMatch(FactElement.class::isInstance)) {
                // every mistake of the fact yields the same block, so it is shown only once
                input = fact(submitted, criterion ? wanted : submitted);
                wantedSolution = fact(wanted, wanted);
            } else if (!renamed) {
                input = declarations(context.owners(), submitted);
                wantedSolution = declarations(context.owners(), wanted);
                if (anchor != null && !added.isEmpty() && context.owners().contains(anchor)) {
                    input = input == null ? added : input + "\n" + added;
                    shown = true;
                }
            }
            blocks.add(block(heading, input, wantedSolution));
        }
        if (anchor != null && !added.isEmpty() && !shown) {
            var input = declarations(Set.of(anchor), submitted);
            blocks.add(block(heading(anchor), input == null ? added : input + "\n" + added,
                declarations(Set.of(anchor), wanted)));
        }
    }

    // only the connections to dimensions that the fact of the scope is connected to as well
    private static String fact(Map<String, AbstractElement> elements, Map<String, AbstractElement> scope) {
        if (!(elements.get("fact") instanceof FactElement fact)) {
            return null;
        }
        var relevant = scope.get("fact") instanceof FactElement selected ? selected.getDimensions() : List.<DimensionElement>of();
        return DfmFragments.block(fact, fact.getDimensions().stream()
            .filter(d -> relevant.stream().anyMatch(s -> DfmNames.same(s.getName(), d.getName()))).toList());
    }

    private static String declarations(Set<AbstractElement> owners, Map<String, AbstractElement> elements) {
        var declarations = owners.stream().map(owner -> elements.get(DfmComparison.key(owner)))
            .filter(Objects::nonNull).map(DfmFragments::block).collect(Collectors.joining("\n"));
        return declarations.isEmpty() ? null : declarations;
    }

    private String block(String heading, String input, String wanted) {
        return "<h4>" + heading + "</h4>" + fragment("dfm.input", input)
            + (level == 3 ? fragment("dfm.solution", wanted) : "");
    }

    String syntax(DfmParseException exception) {
        var result = new StringJoiner("<br>");
        var seen = new LinkedHashSet<String>();
        var examples = EnumSet.noneOf(DfmExample.class);
        for (var error : exception.getErrors()) {
            var block = HtmlUtils.htmlEscape(error.toString(locale));
            if ((level == 2 || level == 3) && error.sourceFragment() != null && !error.sourceFragment().isBlank()) {
                var excerpt = fragment("dfm.input", error.sourceFragment());
                if (level == 3 && error.suggestedCorrection() != null) {
                    excerpt += fragment("dfm.correction", error.suggestedCorrection());
                }
                if (seen.add(excerpt)) block += excerpt;
            }
            if (level == 2) {
                var type = DfmExample.forSyntax(error);
                block += examples.add(type) ? example(type) : "";
            }
            result.add(block);
        }
        return result.toString();
    }

    private String example(DfmExample type) {
        return "<p><strong>" + text("dfm.general") + ":</strong> " + text("dfm.example." + type)
            + "</p>" + (type.source == null ? "" : fragment("dfm.example", type.source));
    }

    private String heading(AbstractElement element) {
        String key = element instanceof FactElement ? "dfm.fact"
            : element instanceof DimensionElement ? "dfm.dimension" : "dfm.hierarchy";
        return text(key) + ": '" + HtmlUtils.htmlEscape(element.getName()) + "'";
    }

    private String fragment(String label, String source) {
        return "<p><strong>" + text(label) + ":</strong></p>"
            + (source == null ? text("dfm.absent") : code(source));
    }

    private String text(String key) {
        return HtmlUtils.htmlEscape(messages.getMessage(key, null, locale));
    }

    private static String code(String source) {
        return "<pre><code>" + HtmlUtils.htmlEscape(source) + "</code></pre>";
    }

}
