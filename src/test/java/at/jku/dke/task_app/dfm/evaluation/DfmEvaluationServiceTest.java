package at.jku.dke.task_app.dfm.evaluation;

import at.jku.dke.etutor.task_app.dto.SubmissionMode;
import at.jku.dke.task_app.dfm.data.entities.DfmEvaluationCriterion;
import at.jku.dke.task_app.dfm.data.repositories.DfmTaskRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.MessageSource;
import org.springframework.context.support.ReloadableResourceBundleMessageSource;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DfmEvaluationServiceTest {
    private final EvaluationService service = new EvaluationService(
        (DfmTaskRepository) null,
        messages()
    );

    @Test
    void awardsPointsForStructurallyEqualDfmModels() {
        var result = service.evaluateDfm(
            "fact Sales { profit; }; dimension Product { product - category; }; Sales - Product;",
            "fact Sales { profit; }; dimension Product { product - category; }; Sales - Product;",
            BigDecimal.TEN, SubmissionMode.SUBMIT, 3, Locale.ENGLISH);

        assertEquals(BigDecimal.TEN, result.points());
        assertEquals("Your solution is correct.", result.generalFeedback());
        assertTrue(result.criteria().get(0).passed());
    }

    @Test
    void ignoresCommentsWhenComparingDfmModels() {
        var result = service.evaluateDfm(
            "// solution\nfact Sales { profit; };",
            "fact Sales { profit; }; // my answer\n",
            BigDecimal.TEN, SubmissionMode.SUBMIT, 3, Locale.ENGLISH);

        assertEquals(BigDecimal.TEN, result.points());
        assertTrue(result.criteria().get(0).passed());
    }

    @Test
    void connectionDescriptionsAreRelevantForGrading() {
        var solution = "fact S { m; }; dimension customer { customer -[customercity]- city; }; S - customer;";

        var same = service.evaluateDfm(solution, solution, BigDecimal.TEN, SubmissionMode.SUBMIT, 0, Locale.ENGLISH);
        var otherLabel = service.evaluateDfm(solution,
            "fact S { m; }; dimension customer { customer -[livesin]- city; }; S - customer;",
            BigDecimal.TEN, SubmissionMode.SUBMIT, 0, Locale.ENGLISH);
        var noLabel = service.evaluateDfm(solution,
            "fact S { m; }; dimension customer { customer - city; }; S - customer;",
            BigDecimal.TEN, SubmissionMode.SUBMIT, 0, Locale.ENGLISH);

        assertEquals(BigDecimal.TEN, same.points());
        assertEquals(BigDecimal.ZERO, otherLabel.points());
        assertEquals(BigDecimal.ZERO, noLabel.points());
    }

    @Test
    void reportsInvalidDfmSyntaxWithoutAwardingPoints() {
        var result = service.evaluateDfm(
            "fact Sales { profit; };",
            "fact Sales { ;",
            BigDecimal.TEN, SubmissionMode.DIAGNOSE, 3, Locale.ENGLISH);

        assertEquals(BigDecimal.ZERO, result.points());
        assertEquals("Your solution is incorrect.", result.generalFeedback());
        assertTrue(!result.criteria().get(0).passed());
    }

    @Test
    void reportsSyntaxErrorsInTheLanguageOfTheSubmission() {
        var german = service.evaluateDfm("fact Sales { profit; };", "fact Sales { a b; c d; };",
            BigDecimal.TEN, SubmissionMode.SUBMIT, 3, Locale.GERMAN);
        var other = service.evaluateDfm("fact Sales { profit; };", "fact Sales { a b; c d; };",
            BigDecimal.TEN, SubmissionMode.SUBMIT, 3, Locale.FRENCH);

        var feedback = german.criteria().get(0).feedback();
        assertEquals(2, feedback.split("<br>").length, feedback);
        assertTrue(feedback.startsWith("Nach dem Faktfeld fehlt &#39;;&#39;."), feedback);
        assertTrue(feedback.contains("(Zeile 1, Spalte 15)"), feedback);
        assertTrue(feedback.contains("(Zeile 1, Spalte 20)"), feedback);
        assertTrue(other.criteria().get(0).feedback().contains("(line 1, column 15)"));
    }

    @Test
    void reportsSyntaxErrorsOfAnEvaluationCriterionInTheLanguageOfTheSubmission() {
        var criterion = new DfmEvaluationCriterion("Fact", BigDecimal.TEN, "fact Sales { a b; };", false, false);
        var model = "fact Sales { profit; };";

        var german = service.evaluateDfm(model, model, BigDecimal.TEN, SubmissionMode.DIAGNOSE, 3, Locale.GERMAN,
            java.util.List.of(criterion));
        var english = service.evaluateDfm(model, model, BigDecimal.TEN, SubmissionMode.DIAGNOSE, 3, Locale.ENGLISH,
            java.util.List.of(criterion));

        assertTrue(german.criteria().get(1).feedback().contains("Nach dem Faktfeld"));
        assertTrue(english.criteria().get(1).feedback().contains("Expected &#39;;&#39; after the fact field."));
    }

    @Test
    void usesTheGermanTextForTheDiagramAlternativeText() {
        var source = "fact Sales { profit; };";

        var result = service.evaluateDfm(source, source, BigDecimal.TEN, SubmissionMode.SUBMIT, 1, Locale.GERMAN);

        assertTrue(result.criteria().stream().anyMatch(criterion -> criterion.feedback().endsWith("alt=\"DFM-Diagramm\">")));
    }

    @Test
    void reportsAllSyntaxErrorsAsEscapedHtmlLines() {
        var result = service.evaluateDfm(
            "fact Sales { profit; };",
            "fact Sales { a b; c d; };",
            BigDecimal.TEN, SubmissionMode.DIAGNOSE, 3, Locale.ENGLISH);

        var feedback = result.criteria().get(0).feedback();
        assertTrue(!result.criteria().get(0).passed());
        assertEquals(2, feedback.split("<br>").length, feedback);
        assertTrue(feedback.startsWith("Expected &#39;;&#39; after the fact field."), feedback);
        assertTrue(feedback.contains("(line 1, column 15)"), feedback);
        assertTrue(feedback.contains("(line 1, column 20)"), feedback);
    }

    @ParameterizedTest
    @EnumSource(value = SubmissionMode.class, names = {"RUN", "DIAGNOSE"})
    void includesPngVisualizationForRunAndDiagnose(SubmissionMode mode) {
        var source = "fact Sales { profit; }; dimension Product { product - category; }; Sales - Product;";

        var result = service.evaluateDfm(source, source, BigDecimal.TEN, mode, 1, Locale.ENGLISH);

        var visualizations = result.criteria().stream()
            .filter(criterion -> criterion.feedback().startsWith("<img src=\"data:image/png;base64,"))
            .toList();
        assertEquals(1, visualizations.size());
        var feedback = visualizations.get(0).feedback();
        assertTrue(feedback.endsWith("\" alt=\"DFM diagram\">"));
        var base64 = feedback.substring("<img src=\"data:image/png;base64,".length(),
            feedback.length() - "\" alt=\"DFM diagram\">".length());
        var png = java.util.Base64.getDecoder().decode(base64);
        assertEquals((byte) 0x89, png[0]);
        assertEquals("PNG", new String(png, 1, 3, StandardCharsets.US_ASCII));
        assertTrue(visualizations.get(0).passed());
    }

    @Test
    void runAtLevelZeroShowsOnlySyntaxAndDiagramWithoutPoints() {
        var source = "fact Sales { profit; };";
        var criterion = new DfmEvaluationCriterion("Sales", BigDecimal.TEN, source, false, false);

        var result = service.evaluateDfm(source, source, BigDecimal.TEN,
            SubmissionMode.RUN, 0, Locale.ENGLISH, java.util.List.of(criterion));

        assertEquals("", result.generalFeedback());
        assertEquals(BigDecimal.ZERO, result.points());
        assertEquals(2, result.criteria().size());
        assertEquals("Syntax", result.criteria().getFirst().name());
        assertEquals("Valid DFM model", result.criteria().getFirst().feedback());
        assertTrue(result.criteria().getLast().feedback().startsWith("<img "));

        for (int level = 1; level <= 3; level++) {
            var higher = service.evaluateDfm(source, source, BigDecimal.TEN,
                SubmissionMode.RUN, level, Locale.ENGLISH, java.util.List.of(criterion));
            assertEquals(BigDecimal.ZERO, higher.points());
            assertEquals(2, higher.criteria().size());
            assertEquals("Syntax", higher.criteria().getFirst().name());
        }

        var invalid = service.evaluateDfm(source, "fact Sales { a b; };", BigDecimal.TEN,
            SubmissionMode.RUN, 0, Locale.GERMAN);
        assertEquals(1, invalid.criteria().size());
        assertEquals("Ihre Eingabe enthält Syntaxfehler.", invalid.criteria().getFirst().feedback());
    }

    @Test
    void showsTheWholeDimensionAndIgnoresAdditionsOutsideTheCriterion() {
        var solution = "fact S { m; }; dimension day { day - month; day - week = months; }; dimension p { p; };"
            + " S - day; S - p;";
        var criteria = java.util.List.of(
            new DfmEvaluationCriterion("day", BigDecimal.valueOf(5),
                "dimension day { day - month; day - week = months; };", false, false),
            new DfmEvaluationCriterion("p", BigDecimal.valueOf(5), "dimension p { p; };", false, false));
        var expected = "<pre><code>dimension day {\n  day - month;\n  day - week = months;\n};</code></pre>";

        var branch = service.evaluateDfm(solution, solution.replace("months; }", "months; day - w; }"),
            BigDecimal.TEN, SubmissionMode.DIAGNOSE, 3, Locale.ENGLISH, criteria).criteria();
        var dimension = service.evaluateDfm(solution, solution + " dimension x { x - y; }; S - x;",
            BigDecimal.TEN, SubmissionMode.DIAGNOSE, 3, Locale.ENGLISH, criteria).criteria();

        var feedback = branch.get(1).feedback();
        assertTrue(feedback.contains("day - week = months;\n  day - w;\n};") && feedback.endsWith(expected), feedback);
        assertEquals("Criterion passed.", branch.get(2).feedback());
        assertEquals("Criterion passed.", dimension.get(1).feedback());
        assertEquals("Criterion passed.", dimension.get(2).feedback());
    }

    @Test
    void awardsIndividualCriterionPoints() {
        var criteria = java.util.List.of(
            new DfmEvaluationCriterion("Profit", BigDecimal.valueOf(4),
                "fact Sales { profit; };", false, false),
            new DfmEvaluationCriterion("Product", BigDecimal.valueOf(6),
                "dimension Product { product - category; };", true, false)
        );

        var result = service.evaluateDfm(
            "fact Sales { profit; }; dimension Product { product - category; }; Sales - Product;",
            "fact Sales { profit; }; dimension Product { product - category; }; Sales - Product;",
            BigDecimal.TEN, SubmissionMode.DIAGNOSE, 3, Locale.ENGLISH, criteria);

        assertEquals(BigDecimal.TEN, result.points());
        assertEquals(4, result.criteria().size());
        assertTrue(result.criteria().stream().allMatch(c -> c.passed()));
    }

    @Test
    void factDimensionConnectionDescriptionsAreRelevantForGrading() {
        var solution = "fact S { m; }; dimension T { T; }; S -[soldat]- T;";

        var same = service.evaluateDfm(solution, solution, BigDecimal.TEN, SubmissionMode.SUBMIT, 0, Locale.ENGLISH);
        var otherLabel = service.evaluateDfm(solution, "fact S { m; }; dimension T { T; }; S -[x]- T;",
            BigDecimal.TEN, SubmissionMode.SUBMIT, 0, Locale.ENGLISH);
        var noLabel = service.evaluateDfm(solution, "fact S { m; }; dimension T { T; }; S - T;",
            BigDecimal.TEN, SubmissionMode.SUBMIT, 0, Locale.ENGLISH);

        assertEquals(BigDecimal.TEN, same.points());
        assertEquals(BigDecimal.ZERO, otherLabel.points());
        assertEquals(BigDecimal.ZERO, noLabel.points());
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "fact sales { Profit; {descriptive} Clerk; }; dimension Time { Day - Month; }; sales -[Sold]- Time;",
        "fact Sales { profit; {descriptive} Clerk; }; dimension Time { Day - Month; }; Sales -[Sold]- Time;",
        "fact Sales { Profit; {descriptive} clerk; }; dimension Time { Day - Month; }; Sales -[Sold]- Time;",
        "fact Sales { Profit; {descriptive} Clerk; }; dimension time { Day - Month; }; Sales -[Sold]- time;",
        "fact Sales { Profit; {descriptive} Clerk; }; dimension Time { Day - month; }; Sales -[Sold]- Time;",
        "fact Sales { Profit; {descriptive} Clerk; }; dimension Time { Day - Month; }; Sales -[sold]- Time;"
    })
    void namesAreComparedCaseSensitivelyForGrading(String input) {
        var solution = "fact Sales { Profit; {descriptive} Clerk; }; dimension Time { Day - Month; };"
            + " Sales -[Sold]- Time;";
        var same = service.evaluateDfm(solution, solution, BigDecimal.TEN, SubmissionMode.SUBMIT, 3, Locale.ENGLISH);
        var different = service.evaluateDfm(solution, input, BigDecimal.TEN, SubmissionMode.SUBMIT, 3, Locale.ENGLISH);
        assertEquals(BigDecimal.TEN, same.points());
        assertEquals(BigDecimal.ZERO, different.points());
        assertTrue(different.criteria().getFirst().passed());
    }

    @Test
    void criteriaCompareNamesCaseSensitively() {
        var criteria = java.util.List.of(
            new DfmEvaluationCriterion("Fact", BigDecimal.valueOf(5), "fact Sales { profit; };", false, false),
            new DfmEvaluationCriterion("Dimension", BigDecimal.valueOf(5),
                "dimension Time { Time - month; };", false, false));

        var result = service.evaluateDfm("fact Sales { profit; }; dimension Time { Time - month; }; Sales - Time;",
            "fact Sales { PROFIT; }; dimension Time { Time - Month; }; Sales - Time;",
            BigDecimal.TEN, SubmissionMode.SUBMIT, 0, Locale.ENGLISH, criteria);

        assertEquals(BigDecimal.ZERO, result.points());
    }

    @ParameterizedTest
    @ValueSource(strings = {"shared", "cross"})
    void hierarchyReferencesAndCriteriaDistinguishCase(String marker) {
        var solution = "hierarchy Place { Place - Region; }; dimension Shop { a - {" + marker
            + "} Place; a - b - {" + marker + "} Place; };";
        var input = solution.replace("Place", "place");
        var criterion = new DfmEvaluationCriterion("Place", BigDecimal.TEN,
            "hierarchy Place { Place - Region; };", false, false);

        assertEquals(BigDecimal.ZERO, service.evaluateDfm(solution, input, BigDecimal.TEN,
            SubmissionMode.SUBMIT, 3, Locale.ENGLISH).points());
        assertEquals(BigDecimal.ZERO, service.evaluateDfm(solution, input, BigDecimal.TEN,
            SubmissionMode.SUBMIT, 3, Locale.ENGLISH, java.util.List.of(criterion)).points());
        assertEquals(BigDecimal.TEN, service.evaluateDfm(solution, solution, BigDecimal.TEN,
            SubmissionMode.SUBMIT, 0, Locale.ENGLISH, java.util.List.of(criterion)).points());
    }

    @Test
    void factConnectionOptionalityMultiplicityAndRolesAreRelevantForGrading() {
        var prefix = "fact S { m; }; dimension T { T; }; ";
        var solution = prefix + "S (-[shipping]-) T; S =[billing]= T;";
        var same = service.evaluateDfm(solution, prefix + "S =[billing]= T; S (-[shipping]-) T;",
            BigDecimal.TEN, SubmissionMode.SUBMIT, 0, Locale.ENGLISH);
        var missingOptionality = service.evaluateDfm(solution, prefix + "S -[shipping]- T; S =[billing]= T;",
            BigDecimal.TEN, SubmissionMode.SUBMIT, 0, Locale.ENGLISH);
        var missingMultiplicity = service.evaluateDfm(solution, prefix + "S (-[shipping]-) T; S -[billing]- T;",
            BigDecimal.TEN, SubmissionMode.SUBMIT, 0, Locale.ENGLISH);
        assertEquals(BigDecimal.TEN, same.points());
        assertEquals(BigDecimal.ZERO, missingOptionality.points());
        assertEquals(BigDecimal.ZERO, missingMultiplicity.points());
    }

    @Test
    void factCriterionMatchesEachExpectedConnectionOnlyOnce() {
        var criterion = new DfmEvaluationCriterion("Connections", BigDecimal.TEN,
            "fact S { m; }; dimension T { d; }; S - T; S - T;", true, false);
        var result = service.evaluateDfm("fact S { m; };", "fact S { m; }; dimension T { d; }; S - T;",
            BigDecimal.TEN, SubmissionMode.SUBMIT, 0, Locale.ENGLISH, java.util.List.of(criterion));
        assertEquals(BigDecimal.ZERO, result.points());
    }

    @Test
    void partialFactCriterionFindsMatchingAssignmentIndependentOfDimensionOrder() {
        var criterion = new DfmEvaluationCriterion("Connections", BigDecimal.TEN,
            "fact S { m; }; dimension Base { Base - b; }; dimension Full { Full - b; Full - c; }; S - Base; S - Full;",
            true, false);
        var actual = "fact S { m; }; dimension Full { Full - b; Full - c; }; dimension Base { Base - b; }; S - Full; S - Base;";
        var result = service.evaluateDfm(actual, actual,
            BigDecimal.TEN, SubmissionMode.SUBMIT, 0, Locale.ENGLISH, java.util.List.of(criterion));
        assertEquals(BigDecimal.TEN, result.points());
    }

    @Test
    void factCriterionDistinguishesSharedFromSeparateDimensions() {
        var expected = "fact F { m; }; dimension D { D - city; }; F -[shipping]- D; F -[billing]- D;";
        var separate = "fact F { m; }; dimension D1 { D1 - city; }; dimension D2 { D2 - city; }; "
            + "F -[shipping]- D1; F -[billing]- D2;";
        var criterion = new DfmEvaluationCriterion("Dimension roles", BigDecimal.TEN, expected, true, false);
        var result = service.evaluateDfm(expected, separate, BigDecimal.TEN, SubmissionMode.SUBMIT, 0,
            Locale.ENGLISH, java.util.List.of(criterion));
        assertEquals(BigDecimal.ZERO, result.points());

        var reverseCriterion = new DfmEvaluationCriterion("Dimension roles", BigDecimal.TEN, separate, true, false);
        var reverse = service.evaluateDfm(separate, expected, BigDecimal.TEN, SubmissionMode.SUBMIT, 0,
            Locale.ENGLISH, java.util.List.of(reverseCriterion));
        assertEquals(BigDecimal.ZERO, reverse.points());
    }

    @Test
    void dimensionCriterionIgnoresFactConnectionDescription() {
        var criteria = java.util.List.of(
            new DfmEvaluationCriterion("Dimension", BigDecimal.TEN, "dimension T { T; };", false, false),
            new DfmEvaluationCriterion("Connection", BigDecimal.TEN,
                "fact S { m; }; dimension T { T; }; S -[soldat]- T;", false, false));

        var withLabel = service.evaluateDfm("fact S { m; }; dimension T { T; }; S -[soldat]- T;",
            "fact S { m; }; dimension T { T; }; S -[soldat]- T;",
            BigDecimal.valueOf(20), SubmissionMode.DIAGNOSE, 3, Locale.ENGLISH, criteria);
        var withoutLabel = service.evaluateDfm("fact S { m; }; dimension T { T; }; S -[soldat]- T;",
            "fact S { m; }; dimension T { T; }; S - T;",
            BigDecimal.valueOf(20), SubmissionMode.DIAGNOSE, 3, Locale.ENGLISH, criteria);

        assertEquals(BigDecimal.valueOf(20), withLabel.points());
        assertEquals(BigDecimal.TEN, withoutLabel.points());
    }

    private static final String SHARED_MODEL = """
        fact Sales { profit; };
        hierarchy VAT { VAT - vatClass; };
        hierarchy city { city = region; city - country - {cross} VAT; };
        dimension city { {shared} city; };
        dimension customer { customer -[customerCity]- {shared} city; };
        dimension product { product - category - {cross} VAT; };
        Sales -[storeCity]- city;
        Sales - customer;
        Sales - product;
        """;

    @Test
    void hierarchyDeclarationOrderIsIrrelevantForGrading() {
        var reordered = """
            fact Sales { profit; };
            hierarchy city { city - country - {cross} VAT; city = region; };
            hierarchy VAT { VAT - vatClass; };
            dimension city { {shared} city; };
            dimension customer { customer -[customerCity]- {shared} city; };
            dimension product { product - category - {cross} VAT; };
            Sales -[storeCity]- city;
            Sales - customer;
            Sales - product;
            """;

        var result = service.evaluateDfm(SHARED_MODEL, reordered, BigDecimal.TEN, SubmissionMode.SUBMIT, 0,
            Locale.ENGLISH);

        assertEquals(BigDecimal.TEN, result.points());
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "hierarchy city { city - region; city - country - {cross} VAT; };",
        "hierarchy city { city = region; city - country; };",
        "hierarchy city { city = region; city - country - {shared} VAT; };",
        "hierarchy city { city = region; city - country - {cross} VAT; city - zip; };"
    })
    void differentHierarchyDeclarationsAreNotEqual(String city) {
        var input = SHARED_MODEL.replace("hierarchy city { city = region; city - country - {cross} VAT; };", city);

        var result = service.evaluateDfm(SHARED_MODEL, input, BigDecimal.TEN, SubmissionMode.SUBMIT, 0,
            Locale.ENGLISH);

        assertEquals(BigDecimal.ZERO, result.points());
    }

    @Test
    void missingHierarchyDeclarationIsReportedAsSyntaxError() {
        var input = SHARED_MODEL.replace("hierarchy VAT { VAT - vatClass; };", "");

        var result = service.evaluateDfm(SHARED_MODEL, input, BigDecimal.TEN, SubmissionMode.DIAGNOSE, 3,
            Locale.ENGLISH);

        assertEquals(BigDecimal.ZERO, result.points());
        assertTrue(!result.criteria().get(0).passed());
        assertTrue(result.criteria().get(0).feedback().contains("Hierarchy &#39;VAT&#39; is not declared"));
    }

    @Test
    void secondFactIsReportedAsSyntaxError() {
        var result = service.evaluateDfm("fact S { m; };", "fact S { m; };\nfact T { n; };", BigDecimal.TEN,
            SubmissionMode.DIAGNOSE, 3, Locale.ENGLISH);

        assertEquals(BigDecimal.ZERO, result.points());
        assertTrue(!result.criteria().get(0).passed());
        assertTrue(result.criteria().get(0).feedback().contains("only have one fact"));
    }

    @Test
    void hierarchyWithASingleIncomingConnectionIsReportedAsSyntaxError() {
        var input = SHARED_MODEL.replace("dimension customer { customer -[customerCity]- {shared} city; };", "")
            .replace("Sales - customer;", "");

        var result = service.evaluateDfm(SHARED_MODEL, input, BigDecimal.TEN, SubmissionMode.DIAGNOSE, 3,
            Locale.ENGLISH);

        assertEquals(BigDecimal.ZERO, result.points());
        assertTrue(!result.criteria().get(0).passed());
        assertTrue(result.criteria().get(0).feedback().contains("only one connection"));
    }

    @Test
    void awardsCriterionPointsForSharedHierarchies() {
        var criteria = java.util.List.of(
            new DfmEvaluationCriterion("Customer", BigDecimal.valueOf(3),
                "hierarchy city { city; }; dimension customer { customer -[customerCity]- {shared} city; };",
                false, false),
            new DfmEvaluationCriterion("City", BigDecimal.valueOf(4),
                "hierarchy VAT { VAT; }; hierarchy city { city = region; city - country - {cross} VAT; };",
                false, false),
            new DfmEvaluationCriterion("VAT", BigDecimal.valueOf(3),
                "hierarchy VAT { VAT - vatClass; };", true, false));

        var result = service.evaluateDfm(SHARED_MODEL, SHARED_MODEL, BigDecimal.TEN, SubmissionMode.DIAGNOSE, 3,
            Locale.ENGLISH, criteria);

        assertEquals(BigDecimal.TEN, result.points());
        assertTrue(result.criteria().stream().allMatch(c -> c.passed()));
    }

    @Test
    void criteriaWithoutReferencedPartsCheckTheDeclarationOrConnectionOnly() {
        var criteria = java.util.List.of(
            new DfmEvaluationCriterion("Dimension", BigDecimal.valueOf(6),
                "dimension customer { customer -[customerCity]- {shared} city; };", false, false),
            new DfmEvaluationCriterion("Connection", BigDecimal.valueOf(4),
                "Sales -[storeCity]- city;", false, false));

        var passed = service.evaluateDfm(SHARED_MODEL, SHARED_MODEL, BigDecimal.TEN, SubmissionMode.DIAGNOSE, 3,
            Locale.ENGLISH, criteria);
        var failed = service.evaluateDfm(SHARED_MODEL, SHARED_MODEL.replace("[storeCity]", "[shopCity]"),
            BigDecimal.TEN, SubmissionMode.DIAGNOSE, 3, Locale.ENGLISH, criteria);

        assertEquals(BigDecimal.TEN, passed.points());
        assertEquals(BigDecimal.valueOf(6), failed.points());
        assertTrue(failed.criteria().stream()
            .anyMatch(c -> !c.passed() && c.feedback().contains("Sales -[storeCity]- city;")));
    }

    @Test
    void hierarchyCriterionIsNotConfusedWithDimensionOfTheSameName() {
        var criteria = java.util.List.of(
            new DfmEvaluationCriterion("City", BigDecimal.TEN,
                "hierarchy city { city = region; city - country - {cross} VAT; }; hierarchy VAT { VAT; };",
                false, false));
        var otherHierarchy = SHARED_MODEL.replace("city = region;", "city - region;");

        var passed = service.evaluateDfm(SHARED_MODEL, SHARED_MODEL, BigDecimal.TEN, SubmissionMode.DIAGNOSE, 3,
            Locale.ENGLISH, criteria);
        var failed = service.evaluateDfm(SHARED_MODEL, otherHierarchy, BigDecimal.TEN, SubmissionMode.DIAGNOSE, 3,
            Locale.ENGLISH, criteria);

        assertEquals(BigDecimal.TEN, passed.points());
        assertEquals(BigDecimal.ZERO, failed.points());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "dimension T { T - a; T - b; T - c; }; | true  | 10",
        "dimension T { T - a; };               | true  | 10",
        "dimension T { T - a; };               | false | 0",
        "dimension T { T - c; };               | true  | 0",
        "dimension T { T - a; T - b - c; };    | true  | 0"
    })
    void partialCriterionAllowsMissingButNoForeignChains(String input, boolean partial, int points) {
        var criterion = new DfmEvaluationCriterion("T", BigDecimal.TEN, "dimension T { T - a; T - b; };",
            partial, false);

        var result = service.evaluateDfm("dimension T { T - a; T - b; T - c; };", input, BigDecimal.TEN,
            SubmissionMode.DIAGNOSE, 3, Locale.ENGLISH, java.util.List.of(criterion));

        assertEquals(points, result.points().intValueExact());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "dimension T { T; }; dimension X { X - y; }; S - T; S - X; | X - y;",
        "dimension T { T; T - extra; }; S - T;                     | T - extra;",
        "dimension T { T; }; S - T; S (=) T;                       | S (=) T;"
    })
    void additionsFailOnlyTheCriterionForTheWholeSolution(String addition, String shown) {
        var solution = "fact S { m; }; dimension T { T; }; S - T;";
        var input = "fact S { m; }; " + addition;
        var criteria = java.util.List.of(
            new DfmEvaluationCriterion("S", BigDecimal.valueOf(4), "fact S { m; };", true, false),
            new DfmEvaluationCriterion("All", BigDecimal.valueOf(6), solution, false, false));

        var simple = service.evaluateDfm(solution, input, BigDecimal.TEN, SubmissionMode.DIAGNOSE, 1,
            Locale.ENGLISH, criteria);
        var detail = service.evaluateDfm(solution, input, BigDecimal.TEN, SubmissionMode.DIAGNOSE, 3,
            Locale.ENGLISH, criteria);

        assertEquals(BigDecimal.valueOf(4), simple.points());
        assertEquals("Your solution is incorrect.", simple.generalFeedback());
        assertEquals("Criterion passed.", detail.criteria().get(1).feedback());
        assertEquals("Criterion not met.", simple.criteria().get(2).feedback());
        var feedback = detail.criteria().get(2).feedback();
        assertEquals(1, feedback.split("<h4>").length - 1, feedback);
        assertTrue(feedback.contains("<h4>Whole model</h4>") && feedback.contains(shown), feedback);
        assertTrue(feedback.contains("<code>fact S {\n  m;\n};\ndimension T {\n  T;\n};\nS - T;</code>"), feedback);
    }

    @Test
    void connectionCriterionComparesOnlyTheConnection() {
        var solution = "fact Sales { amount; }; dimension City { City - Region; }; dimension Time { Time - Month; }; "
            + "Sales -[store]- City; Sales - Time;";
        var criteria = java.util.List.of(new DfmEvaluationCriterion("Sales-City", BigDecimal.TEN,
            "fact Sales { amount; }; dimension City { City - Region; }; Sales -[store]- City;", false, false));

        var otherMistakes = service.evaluateDfm(solution, solution.replace("amount", "amout").replace("Region", "Area"),
            BigDecimal.TEN, SubmissionMode.DIAGNOSE, 3, Locale.ENGLISH, criteria);
        var wrong = service.evaluateDfm(solution, solution.replace("-[store]-", "(-)").replace("amount", "amout"),
            BigDecimal.TEN, SubmissionMode.DIAGNOSE, 3, Locale.ENGLISH, criteria).criteria().get(1);
        var renamed = service.evaluateDfm(solution, solution.replace("Sales", "Purchase"),
            BigDecimal.TEN, SubmissionMode.DIAGNOSE, 3, Locale.ENGLISH, criteria).criteria().get(1);
        var hint = service.evaluateDfm(solution, solution.replace("-[store]-", "-"),
            BigDecimal.TEN, SubmissionMode.DIAGNOSE, 2, Locale.ENGLISH, criteria).criteria().get(1).feedback();

        assertEquals(BigDecimal.TEN, otherMistakes.points());
        assertEquals("Criterion not met.<h4>Connection: &#39;Sales - City&#39;</h4>"
            + "<p><strong>Your input:</strong></p><pre><code>Sales (-) City;</code></pre>"
            + "<p><strong>Expected solution:</strong></p><pre><code>Sales -[store]- City;</code></pre>", wrong.feedback());
        assertTrue(!renamed.passed() && renamed.feedback().contains("<code>Purchase -[store]- City;</code>"),
            renamed.feedback());
        // level 2 shows the own connection and an example, but not the solution
        assertEquals(2, hint.split("<pre>").length - 1, hint);
        assertTrue(hint.contains("<code>Sales - City;</code>") && hint.contains("Booking -[buyer]- Person;"), hint);
        assertTrue(!hint.contains("store") && !hint.contains("Expected solution"), hint);
    }

    @ParameterizedTest
    @EnumSource(value = SubmissionMode.class, names = {"DIAGNOSE", "SUBMIT"})
    void limitsFeedbackWithoutChangingPoints(SubmissionMode mode) {
        var solution = "fact Sales { amount; };";
        var criteria = java.util.List.of(new DfmEvaluationCriterion("Sales", BigDecimal.TEN, solution, false, false));
        var valid = service.evaluateDfm(solution, solution, BigDecimal.TEN, mode, 0, Locale.ENGLISH, criteria);
        assertEquals(BigDecimal.TEN, valid.points());
        assertEquals("", valid.generalFeedback());
        assertEquals(2, valid.criteria().size());
        assertTrue(valid.criteria().getFirst().passed());
        assertTrue(valid.criteria().getLast().feedback().startsWith("<img "));

        var invalid = service.evaluateDfm(solution, "fact Sales { a b; };", BigDecimal.TEN, mode, 0, Locale.GERMAN);
        assertEquals("", invalid.generalFeedback());
        assertEquals(1, invalid.criteria().size());
        assertEquals("Ihre Eingabe enthält Syntaxfehler.", invalid.criteria().getFirst().feedback());

        var wrong = service.evaluateDfm(solution, "fact Sales { other; };", BigDecimal.TEN, mode, 1, Locale.ENGLISH);
        assertEquals("Your solution is incorrect.", wrong.generalFeedback());
        assertEquals(mode == SubmissionMode.DIAGNOSE,
            wrong.criteria().stream().anyMatch(c -> c.feedback().equals("The submitted DFM model differs from the solution.")));
    }

    @Test
    void submitAwardsCriterionPointsWithoutListingCriteria() {
        var solution = "fact Sales { amount; };";
        var criteria = java.util.List.of(new DfmEvaluationCriterion("Sales", BigDecimal.TEN, solution, false, false));

        var result = service.evaluateDfm(solution, solution, BigDecimal.TEN, SubmissionMode.SUBMIT, 3,
            Locale.ENGLISH, criteria);

        assertEquals(BigDecimal.TEN, result.points());
        assertEquals(2, result.criteria().size());
        assertTrue(result.criteria().stream().noneMatch(c -> c.name().equals("Sales")));
    }

    @ParameterizedTest
    @EnumSource(DfmExample.class)
    void examplesAreValidModelsWithHintsInBothLanguages(DfmExample example) {
        if (example.source != null) {
            new at.jku.dke.dfm.core.parser.DfmParser().parse(example.source);
        }
        for (var locale : java.util.List.of(Locale.ENGLISH, Locale.GERMAN)) {
            assertTrue(!messages().getMessage("dfm.example." + example, null, locale).isBlank());
        }
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "fact S { m; }; dimension T { T - a; }; S - T; dimension X { X - y; }; S - X; | elements that are not required",
        "fact R { m; }; dimension T { T - a; }; R - T;                                | upper and lower case matter",
        "fact S { {descriptive} m; }; dimension T { T - a; }; S - T;                  | measure without a marker",
        "fact S { m; }; dimension T { T - a; }; S (-) T;                              | Booking (-) Person;",
        "foo S { m; };                                                                | consists of declarations"
    })
    void hintsMatchTheKindOfMistake(String input, String hint) {
        var feedback = service.evaluateDfm("fact S { m; }; dimension T { T - a; }; S - T;", input, BigDecimal.TEN,
            SubmissionMode.DIAGNOSE, 2, Locale.ENGLISH).criteria().stream().map(c -> c.feedback()).reduce("", String::concat);

        assertEquals(1, feedback.split("<strong>General:</strong>").length - 1, feedback);
        assertTrue(feedback.contains(hint), feedback);
    }

    @Test
    void showsEachExampleOncePerCriterionAndWholeDimensions() {
        var mode = SubmissionMode.DIAGNOSE;
        var solution = "dimension Time { Time - Month - Year; Time - Weekday; }; "
            + "dimension Product { Product - Category - Range; };";
        var input = solution.replace("Month - ", "").replace("Category - ", "");
        var criteria = java.util.List.of(
            new DfmEvaluationCriterion("Time", BigDecimal.ONE, "dimension Time { Time - Month - Year; };", true, false),
            new DfmEvaluationCriterion("Product", BigDecimal.ONE, "dimension Product { Product - Category - Range; };", true, false));
        var hints = service.evaluateDfm(solution, input, BigDecimal.TWO, mode, 2, Locale.GERMAN, criteria);
        var html = hints.criteria().stream().map(c -> c.feedback()).reduce("", String::concat);
        for (int i = 1; i <= 2; i++) {
            assertEquals(2, hints.criteria().get(i).feedback().split("<pre>").length - 1);
        }
        assertTrue(html.contains("City - Region - Country;"));
        assertTrue(!html.contains("Month") && !html.contains("Category"));

        var detail = service.evaluateDfm(solution, input, BigDecimal.TWO, mode, 3, Locale.GERMAN, criteria);
        var time = detail.criteria().get(1).feedback();
        assertTrue(time.contains("Time - Year;") && time.contains("Time - Month - Year;"), time);
        assertTrue(!time.contains("Category") && !time.contains("City"));
        var full = service.evaluateDfm(solution, input, BigDecimal.TWO, mode, 3, Locale.ENGLISH);
        var feedback = full.criteria().getLast().feedback();
        assertTrue(feedback.contains("Product - Category - Range;") && feedback.contains("Time - Month - Year;"));
    }

    @Test
    void syntaxExamplesAreLocalizedAndInputIsEscaped() {
        var solution = "fact Sales { amount; };";
        var hints = service.evaluateDfm(solution, "fact Sales { a b; c d; };", BigDecimal.TEN,
            SubmissionMode.SUBMIT, 2, Locale.GERMAN).criteria().getFirst().feedback();
        assertEquals(3, hints.split("<pre>").length - 1);
        assertTrue(hints.contains("<strong>Generell:</strong> Deklarieren Sie jede Kennzahl")
            && hints.contains("<strong>Beispiel:</strong></p><pre>"), hints);
        var detail = service.evaluateDfm(solution, "fact Sales { amount <tag>; };", BigDecimal.TEN,
            SubmissionMode.SUBMIT, 3, Locale.ENGLISH).criteria().getFirst().feedback();
        assertTrue(detail.contains("&lt;tag&gt;") && !detail.contains("<tag>"), detail);
        assertTrue(!detail.contains("Expected solution") && !detail.contains("Suggested syntax correction"), detail);
    }

    @Test
    void missingPartialDimensionDoesNotRevealOtherSolutionBranches() {
        var solution = "dimension Time { Time - Month; Time - Secret; }; dimension Other { Other; };";
        var criterion = new DfmEvaluationCriterion("Time", BigDecimal.TEN, "dimension Time { Time - Month; };", true, false);
        var result = service.evaluateDfm(solution, "dimension Other { Other; };", BigDecimal.TEN,
            SubmissionMode.DIAGNOSE, 3, Locale.ENGLISH, java.util.List.of(criterion));
        var feedback = result.criteria().get(1).feedback();
        assertTrue(feedback.contains("Not present") && feedback.contains("Time - Month;"), feedback);
        assertTrue(!feedback.contains("Secret") && !feedback.contains("Other"), feedback);
    }

    @Test
    void syntaxFeedbackDoesNotGuessMissingLevelsFromTheSolution() {
        var solution = "dimension Time { Time - Month - Year; Time - Secret; };";
        var criterion = new DfmEvaluationCriterion("Time", BigDecimal.TEN,
            "dimension Time { Time - Month - Year; };", true, false);
        var input = "dimension Time {\n Time - Month - ;\n Time - Secret - ;\n};";
        var feedback = service.evaluateDfm(solution, input, BigDecimal.TEN, SubmissionMode.DIAGNOSE,
            3, Locale.ENGLISH, java.util.List.of(criterion)).criteria().getFirst().feedback();
        assertTrue(feedback.contains("<code>Time - Month - ;</code>"), feedback);
        assertTrue(!feedback.contains("Year") && !feedback.contains("Expected solution"), feedback);
    }

    @ParameterizedTest
    @EnumSource(value = SubmissionMode.class, names = {"DIAGNOSE", "SUBMIT"})
    void showsMissingSemicolonAtActualConnectionInsteadOfBlankEndOfInput(SubmissionMode mode) {
        var input = "fact Sales {\n profit;\n {descriptive} accountant;\n};\n"
            + "dimension customer {\n customer (-[customerCity]-) {shared} city;\n};\nSales - customer\n\n";
        for (int level = 1; level <= 3; level++) {
            var feedback = service.evaluateDfm("fact Sales { secret; };", input, BigDecimal.TEN,
                mode, level, Locale.GERMAN).criteria().getFirst().feedback();
            assertTrue(feedback.contains("Fakt &#39;Sales&#39;") && feedback.contains("Dimension &#39;customer&#39;")
                && feedback.contains("(Zeile 8, Spalte 17)"), feedback);
            assertEquals(level == 2, feedback.contains("Booking - Book;"), feedback);
            assertEquals(level >= 2, feedback.contains("<code>Sales - customer</code>"), feedback);
            assertEquals(level == 3, feedback.contains("Syntaktisch korrigierte Eingabe"), feedback);
            assertEquals(level == 3, feedback.contains("<code>Sales - customer;</code>"), feedback);
            assertTrue(!feedback.contains("secret") && !feedback.contains("Erwartete Lösung"), feedback);
        }
    }

    @Test
    void emptyInputDoesNotProduceAnEmptyCodeBlock() {
        var feedback = service.evaluateDfm("fact Sales { profit; };", "// comment\n\n", BigDecimal.TEN,
            SubmissionMode.SUBMIT, 3, Locale.GERMAN).criteria().getFirst().feedback();
        assertTrue(!feedback.contains("<pre>") && !feedback.contains("Ihre Eingabe:"), feedback);
    }

    @Test
    void renamedDimensionShowsNamesInsteadOfUnchangedBranches() {
        var solution = "dimension City { City - Region; City - State; };";
        var feedback = service.evaluateDfm(solution, solution.replace("City", "Town"), BigDecimal.TEN,
            SubmissionMode.DIAGNOSE, 3, Locale.ENGLISH).criteria().getLast().feedback();
        assertTrue(feedback.contains("<code>Town</code>") && feedback.contains("<code>City</code>"), feedback);
        assertTrue(!feedback.contains("Region") && !feedback.contains("State"), feedback);
    }

    @Test
    void gradesDimensionLevelsIncludingTheFirstOne() {
        var solution = "dimension Time { Time - day; };";
        var different = "dimension Time { day; };";
        var sameResult = service.evaluateDfm(solution, solution, BigDecimal.TEN, SubmissionMode.SUBMIT, 0, Locale.ENGLISH);
        var differentResult = service.evaluateDfm(solution, different, BigDecimal.TEN, SubmissionMode.SUBMIT, 0, Locale.ENGLISH);
        assertEquals(BigDecimal.TEN, sameResult.points());
        assertEquals(BigDecimal.ZERO, differentResult.points());
    }

    @Test
    void renamedDimensionFeedbackDoesNotIgnoreUnrelatedFirstLevels() {
        var parser = new at.jku.dke.dfm.core.parser.DfmParser();
        var solution = parser.parseFragment("dimension Time { day - month; };");
        var input = parser.parseFragment("dimension Date { week - month; };");
        var differences = new DfmComparison().compare(solution, input, solution, false, false);
        assertEquals(2, differences.size());
        assertTrue(differences.stream().allMatch(d -> d.input() == null || d.solution() == null));
    }

    @Test
    void separatesDifferentErrorTypesButShowsEachConnectionOnlyOnce() {
        var solution = "fact Sale { amount; }; dimension City { City - Region; }; "
            + "Sale (=[ship]=) City; Sale -[bill]- City;";
        var input = solution.replace("(=[ship]=)", "-[other]-");
        var hints = service.evaluateDfm(solution, input, BigDecimal.TEN, SubmissionMode.DIAGNOSE, 2, Locale.ENGLISH)
            .criteria().getLast().feedback();
        assertEquals(4, hints.split("<pre>").length - 1, hints);
        assertTrue(!hints.contains("ship") && !hints.contains("Expected solution"), hints);
        var detail = service.evaluateDfm(solution, input, BigDecimal.TEN, SubmissionMode.DIAGNOSE, 3, Locale.ENGLISH)
            .criteria().getLast().feedback();
        assertEquals(2, detail.split("<pre>").length - 1, detail);
        assertTrue(detail.contains("Sale (=[ship]=) City;") && detail.contains("Sale -[other]- City;"), detail);
        assertTrue(detail.contains("bill") && !detail.contains("Region"), detail);
    }

    @Test
    void factCriterionShowsTheFactWithoutConnections() {
        var solution = "fact Sales { amount; }; dimension City { City - Region; }; Sales - City;";
        var fact = new DfmEvaluationCriterion("Fact", BigDecimal.TEN, "fact Sales { amount; };", false, false);

        var feedback = service.evaluateDfm(solution, solution.replace("amount", "amout"), BigDecimal.TEN,
            SubmissionMode.DIAGNOSE, 3, Locale.ENGLISH, java.util.List.of(fact)).criteria().get(1).feedback();

        assertTrue(feedback.contains("<code>fact Sales {\n  amout;\n};</code>")
            && feedback.contains("<code>fact Sales {\n  amount;\n};</code>"), feedback);
    }

    @Test
    void showsTheCompleteFactOnceForSeveralMistakes() {
        var solution = "fact Sales { amount; price; quantity; };";
        var input = "fact Sales { amout; price; {descriptive} quantity; };";
        var criteria = java.util.List.of(new DfmEvaluationCriterion("Sales", BigDecimal.TEN, solution, false, false));
        for (var configured : java.util.List.of(criteria, java.util.List.<DfmEvaluationCriterion>of())) {
            var results = service.evaluateDfm(solution, input, BigDecimal.TEN, SubmissionMode.DIAGNOSE, 3,
                Locale.GERMAN, configured).criteria();
            // without configured criteria the whole-model result follows the diagram
            var feedback = (configured.isEmpty() ? results.getLast() : results.get(1)).feedback();
            assertEquals(2, feedback.split("<pre>").length - 1, feedback);
            assertTrue(feedback.contains("<code>fact Sales {\n  amout;\n  price;\n  {descriptive} quantity;\n};</code>"),
                feedback);
            assertTrue(feedback.contains("<code>fact Sales {\n  amount;\n  price;\n  quantity;\n};</code>"), feedback);
        }
    }

    @Test
    void runNeverAddsHintsOrSolutionFragments() {
        for (int level = 1; level <= 3; level++) {
            var result = service.evaluateDfm("fact Sales { secret; };", "fact Sales { m; };",
                BigDecimal.TEN, SubmissionMode.RUN, level, Locale.ENGLISH);
            assertEquals("Your Input: fact Sales { m; };", result.generalFeedback());
            assertEquals(2, result.criteria().size());
            assertTrue(result.criteria().getLast().feedback().startsWith("<img "));
            var invalid = service.evaluateDfm("fact Sales { secret; };", "fact Sales { x y; };",
                BigDecimal.TEN, SubmissionMode.RUN, level, Locale.ENGLISH);
            assertEquals(1, invalid.criteria().size());
            var syntax = invalid.criteria().getFirst().feedback();
            assertTrue(syntax.contains("after the fact field") && !syntax.contains("<pre>"), syntax);
        }
    }

    @Test
    void runEscapesTheEchoedInput() {
        var feedback = service.evaluateDfm("fact Sales { m; };", "// <img src=x onerror=alert(1)>\nfact Sales { m; };",
            BigDecimal.TEN, SubmissionMode.RUN, 1, Locale.ENGLISH).generalFeedback();

        assertTrue(feedback.contains("&lt;img src=x onerror=alert(1)&gt;") && !feedback.contains("<img"), feedback);
    }

    @Test
    void showsADimensionWithSeveralMistakesOnlyOnce() {
        var solution = "dimension Tag { Tag - Monat -> Jahr; Tag - Woche -> Jahr; Tag - Saison; Tag - Feiertag; };";
        var input = "dimension Tag { Tag - Woche - Wochenjahr; Tag - Monat - Kalenderjahr; Tag - Quartal; Tag - Feiertag; };";
        var feedback = service.evaluateDfm(solution, input, BigDecimal.TEN, SubmissionMode.DIAGNOSE, 3, Locale.GERMAN)
            .criteria().getLast().feedback();
        var blocks = feedback.split("<h4>");
        assertEquals(2, blocks.length, feedback);
        assertTrue(blocks[1].startsWith("Dimension: 'Tag'</h4>"));
        assertTrue(blocks[1].contains("Tag - Quartal;") && blocks[1].contains("Tag - Saison;"), feedback);
    }

    @Test
    void convergenceFeedbackShowsTheDimensionOfTheCriterion() {
        var solution = "dimension Day { Day - Month -> Year; Day - Week -> Year; Day - Private; };";
        var input = solution.replace("Month", "Quarter");
        var criterion = new DfmEvaluationCriterion("Calendar", BigDecimal.TEN,
            "dimension Day { Day - Month -> Year; Day - Week -> Year; };", true, false);
        var feedback = service.evaluateDfm(solution + " dimension Other { Other - Quarter; };",
            input + " dimension Other { Other - Quarter; };", BigDecimal.TEN, SubmissionMode.DIAGNOSE, 3, Locale.ENGLISH,
            java.util.List.of(criterion)).criteria().get(1).feedback();
        assertEquals(2, feedback.split("<code>").length - 1, feedback);
        var expected = feedback.substring(feedback.lastIndexOf("<code>"));
        assertTrue(expected.contains("Day - Month -&gt; Year;") && !expected.contains("Private"), feedback);
    }

    @ParameterizedTest
    @ValueSource(strings = {"shared", "cross"})
    void groupsMissingReferenceWithItsDeclarationAndAffectedDimensions(String marker) {
        var solution = "hierarchy Place { Place - Country; }; dimension Shop { Shop - {"
            + marker + "} Place; Shop - Manager; }; dimension Depot { Depot - {" + marker + "} Place; };";
        var input = "dimension Shop { Shop - Town; Shop - Manager; }; dimension Depot { Depot - Village; };";
        var feedback = service.evaluateDfm(solution, input, BigDecimal.TEN, SubmissionMode.DIAGNOSE, 3, Locale.ENGLISH)
            .criteria().getLast().feedback();
        assertEquals(1, feedback.split("<h4>").length - 1, feedback);
        assertTrue(feedback.contains("Hierarchy: 'Place'") && feedback.contains("Dimension: 'Depot'")
            && feedback.contains("Dimension: 'Shop'"), feedback);
        assertTrue(feedback.contains("hierarchy Place {\n  Place - Country;\n};"), feedback);
        assertTrue(feedback.contains("Shop - {" + marker + "} Place;") && feedback.contains("Depot - {" + marker + "} Place;"));
    }

    @Test
    void referenceContextDoesNotExposeOtherCriteriaOrResolverDeclarations() {
        var solution = "hierarchy Place { Place - Private; }; dimension Shop { Shop - {shared} Place; }; "
            + "dimension Depot { Depot - {shared} Place; Depot - Town; };";
        var criterion = new DfmEvaluationCriterion("Shop", BigDecimal.TEN,
            "hierarchy Place { Place; }; dimension Shop { Shop - {shared} Place; };", true, false);
        var feedback = service.evaluateDfm(solution, "dimension Shop { Shop - Town; };", BigDecimal.TEN,
            SubmissionMode.DIAGNOSE, 3, Locale.ENGLISH, java.util.List.of(criterion)).criteria().get(1).feedback();
        assertTrue(feedback.contains("Dimension: 'Shop'") && feedback.contains("Shop - {shared} Place;"), feedback);
        assertTrue(!feedback.contains("Private") && !feedback.contains("Depot") && !feedback.contains("hierarchy Place"));
    }

    @Test
    void recursionIsNotAConvergence() {
        var solution = "dimension Staff { Staff -[boss]-> Staff; Staff - Team; };";
        var feedback = service.evaluateDfm(solution, solution.replace("boss", "lead"), BigDecimal.TEN,
            SubmissionMode.DIAGNOSE, 3, Locale.ENGLISH).criteria().getLast().feedback();
        assertTrue(feedback.contains("Dimension: 'Staff'") && feedback.contains("Staff -[boss]-&gt; Staff;"), feedback);
    }

    @Test
    void unaffectedReferenceDoesNotPullInOtherDimensions() {
        var solution = "hierarchy Place { Place - Country; }; dimension Shop { Shop - District - {shared} Place; }; "
            + "dimension Depot { Depot - {shared} Place; };";
        var feedback = service.evaluateDfm(solution, solution.replace("Shop - District", "Shop (-) District"),
            BigDecimal.TEN, SubmissionMode.DIAGNOSE, 3, Locale.ENGLISH).criteria().getLast().feedback();
        assertTrue(feedback.contains("Dimension: 'Shop'") && feedback.contains("Shop (-) District"), feedback);
        assertTrue(!feedback.contains("Depot") && !feedback.contains("Country"), feedback);
    }

    private static MessageSource messages() {
        var source = new ReloadableResourceBundleMessageSource();
        source.setBasenames("classpath:messages");
        source.setDefaultEncoding(StandardCharsets.UTF_8.name());
        source.setFallbackToSystemLocale(false);
        return source;
    }
}
