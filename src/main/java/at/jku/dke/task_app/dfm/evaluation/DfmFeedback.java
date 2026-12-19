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
import java.util.Set;
import java.util.StringJoiner;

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

    String compare(List<AbstractElement> actual, List<AbstractElement> scope, boolean criterion, boolean partial) {
        if (level != 2 && level != 3) {
            return "";
        }
        var blocks = new LinkedHashSet<String>();
        var differences = new DfmComparison().compare(solution, actual, scope, criterion, partial);
        if (level == 2) {
            differences.forEach(difference -> blocks.add(example(difference.type())));
        } else {
            for (var context : DfmContext.group(differences, solution, scope, actual)) {
                var heading = String.join(" · ", context.owners().stream().map(this::heading).toList());
                blocks.add("<h4>" + heading + "</h4>" + fragment("dfm.input", context.input())
                    + fragment("dfm.solution", context.solution()));
            }
        }
        return String.join("", blocks);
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
