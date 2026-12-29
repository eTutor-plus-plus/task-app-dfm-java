package at.jku.dke.task_app.dfm.evaluation;

import at.jku.dke.dfm.core.models.ast.AbstractElement;
import at.jku.dke.dfm.core.models.ast.DimensionElement;
import at.jku.dke.dfm.core.models.ast.FactElement;
import at.jku.dke.dfm.core.parser.DfmParseException;
import org.springframework.context.MessageSource;
import org.springframework.web.util.HtmlUtils;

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
    private final Set<DfmExample> examples = EnumSet.noneOf(DfmExample.class);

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
        if (level == 2) {
            differences.forEach(difference -> blocks.add(example(difference.type())));
        } else {
            details(blocks, differences, actual, scope, selected);
        }
        return String.join("", blocks);
    }

    // dimensions and hierarchies are shown completely; additional dimensions are listed with the first dimension
    private void details(Set<String> blocks, Set<DfmComparison.Difference> differences, List<AbstractElement> actual,
                         List<AbstractElement> scope, List<AbstractElement> selected) {
        var expected = DfmComparison.index(solution);
        var wanted = DfmComparison.index(selected);
        var submitted = DfmComparison.index(actual);
        var anchor = expected.values().stream().filter(DimensionElement.class::isInstance).findFirst()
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
            if (!renamed && context.owners().stream().noneMatch(FactElement.class::isInstance)) {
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

    private static String declarations(Set<AbstractElement> owners, Map<String, AbstractElement> elements) {
        var declarations = owners.stream().map(owner -> elements.get(DfmComparison.key(owner)))
            .filter(Objects::nonNull).map(DfmFragments::block).collect(Collectors.joining("\n"));
        return declarations.isEmpty() ? null : declarations;
    }

    private String block(String heading, String input, String wanted) {
        return "<h4>" + heading + "</h4>" + fragment("dfm.input", input) + fragment("dfm.solution", wanted);
    }

    String syntax(DfmParseException exception) {
        var result = new StringJoiner("<br>");
        var seen = new LinkedHashSet<String>();
        for (var error : exception.getErrors()) {
            var block = HtmlUtils.htmlEscape(error.toString(locale));
            if (level == 2) {
                block += example(DfmExample.forSyntax(error));
            } else if (level == 3 && error.sourceFragment() != null && !error.sourceFragment().isBlank()) {
                var excerpt = fragment("dfm.input", error.sourceFragment());
                if (error.suggestedCorrection() != null) {
                    excerpt += fragment("dfm.correction", error.suggestedCorrection());
                }
                if (seen.add(excerpt)) block += excerpt;
            }
            result.add(block);
        }
        return result.toString();
    }

    private String example(DfmExample type) {
        if (!examples.add(type)) {
            return "";
        }
        return "<p><strong>" + text("dfm.example") + ":</strong> " + text("dfm.example." + type)
            + "</p>" + code(type.source);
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
