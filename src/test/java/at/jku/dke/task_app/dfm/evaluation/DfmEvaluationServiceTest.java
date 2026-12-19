package at.jku.dke.task_app.dfm.evaluation;

import at.jku.dke.etutor.task_app.dto.SubmissionMode;
import at.jku.dke.task_app.dfm.data.entities.DfmEvaluationCriterion;
import at.jku.dke.task_app.dfm.data.repositories.DfmTaskRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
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
        assertTrue(feedback.startsWith("Nach dem Faktfeld wurde &#39;;&#39; erwartet."), feedback);
        assertTrue(feedback.contains("(Zeile 1, Spalte 16)"), feedback);
        assertTrue(feedback.contains("(Zeile 1, Spalte 21)"), feedback);
        assertTrue(other.criteria().get(0).feedback().contains("(line 1, column 16)"));
    }

    @Test
    void reportsSyntaxErrorsOfAnEvaluationCriterionInTheLanguageOfTheSubmission() {
        var criterion = new DfmEvaluationCriterion("Fact", BigDecimal.TEN, "fact Sales { a b; };", false, false);
        var model = "fact Sales { profit; };";

        var german = service.evaluateDfm(model, model, BigDecimal.TEN, SubmissionMode.DIAGNOSE, 3, Locale.GERMAN,
            java.util.List.of(criterion));
        var english = service.evaluateDfm(model, model, BigDecimal.TEN, SubmissionMode.DIAGNOSE, 3, Locale.ENGLISH,
            java.util.List.of(criterion));

        assertTrue(german.criteria().get(0).feedback().contains("Nach dem Faktfeld"));
        assertTrue(english.criteria().get(0).feedback().contains("Expected &#39;;&#39; after fact field."));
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
        assertTrue(feedback.startsWith("Expected &#39;;&#39; after fact field."), feedback);
        assertTrue(feedback.contains("(line 1, column 16)"), feedback);
        assertTrue(feedback.contains("(line 1, column 21)"), feedback);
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
    void omitsPngVisualizationWhenFeedbackIsDisabled() {
        var source = "fact Sales { profit; };";

        var result = service.evaluateDfm(source, source, BigDecimal.TEN,
            SubmissionMode.RUN, 0, Locale.ENGLISH);

        assertTrue(result.criteria().stream().noneMatch(criterion -> criterion.feedback().contains("<img ")));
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
        assertEquals(3, result.criteria().size());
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

    @Test
    void namesAreComparedCaseInsensitivelyForGrading() {
        var solution = "fact Sales { Profit; {descriptive} Clerk; }; dimension Time { Time - Month; Time - Week; };"
            + " Sales -[Sold]- Time;";
        var input = "FACT sales { PROFIT; {descriptive} CLERK; }; DIMENSION TIME { time - WEEK; TIME - month; };"
            + " SALES -[sold]- time;";

        var result = service.evaluateDfm(solution, input, BigDecimal.TEN, SubmissionMode.SUBMIT, 0, Locale.ENGLISH);
        var different = service.evaluateDfm(solution, input.replace("PROFIT", "LOSS"), BigDecimal.TEN,
            SubmissionMode.SUBMIT, 0, Locale.ENGLISH);

        assertEquals(BigDecimal.TEN, result.points());
        assertEquals(BigDecimal.ZERO, different.points());
    }

    @Test
    void criteriaCompareNamesCaseInsensitively() {
        var criteria = java.util.List.of(
            new DfmEvaluationCriterion("Fact", BigDecimal.valueOf(5), "fact Sales { profit; };", false, false),
            new DfmEvaluationCriterion("Dimension", BigDecimal.valueOf(5),
                "dimension Time { Time - month; };", false, false));

        var result = service.evaluateDfm("fact Sales { profit; }; dimension Time { Time - month; }; Sales - Time;",
            "fact SALES { PROFIT; }; dimension TIME { time - Month; }; sales - time;",
            BigDecimal.TEN, SubmissionMode.SUBMIT, 0, Locale.ENGLISH, criteria);

        assertEquals(BigDecimal.TEN, result.points());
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
        var result = service.evaluateDfm("fact S { m; };", actual,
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
        assertTrue(result.criteria().get(0).feedback().contains("Hierarchy VAT is not declared"));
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

    @Test
    void partialHierarchyCriterionAcceptsAdditionalChains() {
        var criteria = java.util.List.of(
            new DfmEvaluationCriterion("City", BigDecimal.TEN, "hierarchy city { city = region; };", true, false));
        var withExtraChain = SHARED_MODEL.replace("city = region;", "city = region; city - zip;");
        var withoutRegion = SHARED_MODEL.replace("city = region;", "city - zip;");

        var accepted = service.evaluateDfm(SHARED_MODEL, withExtraChain, BigDecimal.TEN, SubmissionMode.DIAGNOSE, 3,
            Locale.ENGLISH, criteria);
        var rejected = service.evaluateDfm(SHARED_MODEL, withoutRegion, BigDecimal.TEN, SubmissionMode.DIAGNOSE, 3,
            Locale.ENGLISH, criteria);

        assertEquals(BigDecimal.TEN, accepted.points());
        assertEquals(BigDecimal.ZERO, rejected.points());
    }

    private static MessageSource messages() {
        var source = new ReloadableResourceBundleMessageSource();
        source.setBasenames("classpath:messages");
        source.setDefaultEncoding(StandardCharsets.UTF_8.name());
        source.setFallbackToSystemLocale(false);
        return source;
    }
}
