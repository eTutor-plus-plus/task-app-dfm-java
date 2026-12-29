package at.jku.dke.task_app.dfm.evaluation;

import at.jku.dke.dfm.core.models.ast.AbstractElement;
import at.jku.dke.dfm.core.models.ast.DfmNames;
import at.jku.dke.dfm.core.models.ast.DimensionElement;
import at.jku.dke.dfm.core.models.ast.FactElement;
import at.jku.dke.dfm.core.models.ast.Hierarchy;
import at.jku.dke.dfm.core.models.ast.HierarchyDefinitionElement;
import at.jku.dke.dfm.core.models.ast.Level;
import at.jku.dke.dfm.core.models.enums.ConnectionType;
import at.jku.dke.dfm.core.models.enums.LevelType;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

final class DfmFragments {
    private DfmFragments() {}

    static List<Hierarchy> chains(AbstractElement element) {
        return element instanceof DimensionElement dimension ? dimension.getHierarchies()
            : ((HierarchyDefinitionElement) element).getHierarchies();
    }

    static List<String> fields(FactElement fact) {
        var fields = new ArrayList<String>();
        fact.getMeasures().forEach(name -> fields.add(name + ";"));
        fact.getDescriptives().forEach(name -> fields.add("{descriptive} " + name + ";"));
        return fields;
    }

    static String declaration(AbstractElement element) {
        return declaration(element, element);
    }

    /** A complete dimension or hierarchy declaration with one chain per line. */
    static String block(AbstractElement element) {
        var keyword = element instanceof DimensionElement ? "dimension " : "hierarchy ";
        return keyword + element.getName() + " {\n"
            + chains(element).stream().map(h -> "  " + chain(h) + "\n").collect(Collectors.joining())
            + "};";
    }

    /** A complete fact declaration, followed by its connections to the given dimensions. */
    static String block(FactElement fact, List<DimensionElement> connected) {
        return "fact " + fact.getName() + " {\n"
            + fields(fact).stream().map(field -> "  " + field + "\n").collect(Collectors.joining())
            + "};"
            + connected.stream().map(d -> "\n" + connection(fact, d)).collect(Collectors.joining());
    }

    /** All declarations of a model, followed by the fact-dimension connections. */
    static String model(List<AbstractElement> model) {
        var parts = new ArrayList<String>();
        var connections = new ArrayList<String>();
        for (var element : DfmComparison.index(model).values()) {
            if (element instanceof FactElement fact) {
                parts.add(block(fact, List.of()));
                fact.getDimensions().forEach(d -> connections.add(connection(fact, d)));
            } else {
                parts.add(block(element));
            }
        }
        parts.addAll(connections);
        return parts.isEmpty() ? null : String.join("\n", parts);
    }

    static String declaration(AbstractElement element, AbstractElement scope) {
        if (element instanceof FactElement fact) {
            var selected = fields((FactElement) scope);
            var fields = fields(fact).stream().filter(selected::contains).toList();
            return "fact " + fact.getName() + " { " + String.join(" ", fields) + " };";
        }
        String keyword = element instanceof DimensionElement ? "dimension " : "hierarchy ";
        return keyword + element.getName() + " { "
            + String.join(" ", chains(element).stream().filter(h -> chains(scope).stream().anyMatch(h::structurallyEquals))
                .map(DfmFragments::chain).toList()) + " };";
    }

    static String connection(FactElement fact, DimensionElement dimension) {
        return fact.getName() + connector(dimension.getFactConnectionType(), dimension.getFactConnectionLabel(),
            dimension.isFactConnectionOptional()) + dimension.getName() + ";";
    }

    static String chain(Hierarchy hierarchy) {
        return chain(hierarchy, null);
    }

    static String chain(Hierarchy hierarchy, String throughLevel) {
        var result = new StringBuilder();
        for (Level level = hierarchy.getHead(); level != null; level = level.getNextLevel()) {
            if (level.isOptional()) {
                result.append('(');
            }
            if (level.getLevelType() != LevelType.LEVEL) {
                result.append('{').append(level.getLevelType().name().toLowerCase(Locale.ROOT)).append("} ");
            }
            result.append(level.getName());
            if (level.isOptional()) {
                result.append(')');
            }
            if (DfmNames.same(level.getName(), throughLevel)) {
                break;
            }
            if (level.getNextLevel() != null) {
                result.append(connector(level.getConnectionType(), level.getConnectionLabel(), level.isConnectionOptional()));
            }
        }
        return result.append(';').toString();
    }

    private static String connector(ConnectionType type, String label, boolean optional) {
        String symbol = type.getSymbol();
        if (label != null) {
            symbol = symbol.charAt(0) + "[" + label + "]" + symbol;
        }
        return optional ? " (" + symbol + ") " : " " + symbol + " ";
    }
}
