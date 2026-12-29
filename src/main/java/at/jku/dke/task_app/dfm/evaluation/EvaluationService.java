package at.jku.dke.task_app.dfm.evaluation;

import at.jku.dke.etutor.task_app.dto.CriterionDto;
import at.jku.dke.etutor.task_app.dto.GradingDto;
import at.jku.dke.etutor.task_app.dto.SubmitSubmissionDto;
import at.jku.dke.task_app.dfm.data.repositories.DfmTaskRepository;
import at.jku.dke.task_app.dfm.data.entities.DfmEvaluationCriterion;
import at.jku.dke.task_app.dfm.dto.DfmSubmissionDto;
import at.jku.dke.dfm.core.models.ast.AbstractElement;
import at.jku.dke.dfm.core.models.ast.DfmNames;
import at.jku.dke.dfm.core.models.ast.DimensionElement;
import at.jku.dke.dfm.core.models.ast.FactElement;
import at.jku.dke.dfm.core.models.ast.Hierarchy;
import at.jku.dke.dfm.core.models.ast.HierarchyDefinitionElement;
import at.jku.dke.dfm.core.visualization.DfmVisualizationService;
import at.jku.dke.dfm.core.parser.DfmParseException;
import at.jku.dke.dfm.core.parser.DfmParser;
import at.jku.dke.etutor.task_app.dto.SubmissionMode;
import jakarta.persistence.EntityNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.HtmlUtils;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Service that evaluates submissions.
 */
@Service
public class EvaluationService {
    private static final Logger LOG = LoggerFactory.getLogger(EvaluationService.class);

    private final DfmTaskRepository taskRepository;
    private final MessageSource messageSource;
    private final DfmParser parser;
    private final DfmVisualizationService visualizationService;

    /**
     * Creates a new instance of class {@link EvaluationService}.
     *
     * @param taskRepository The task repository.
     * @param messageSource  The message source.
     */
    public EvaluationService(DfmTaskRepository taskRepository, MessageSource messageSource) {
        this.taskRepository = taskRepository;
        this.messageSource = messageSource;
        this.parser = new DfmParser();
        this.visualizationService = new DfmVisualizationService();
    }

    /**
     * Evaluates a input.
     *
     * @param submission The input to evaluate.
     * @return The evaluation result.
     */
    @Transactional
    public GradingDto evaluate(SubmitSubmissionDto<DfmSubmissionDto> submission) {
        var task = this.taskRepository.findById(submission.taskId()).orElseThrow(() -> new EntityNotFoundException("Task " + submission.taskId() + " does not exist."));
        LOG.info("Evaluating input for task {} with mode {} and feedback-level {}", submission.taskId(), submission.mode(), submission.feedbackLevel());
        return evaluateDfm(task.getSolution(), submission.submission().input(), task.getMaxPoints(),
            submission.mode(), submission.feedbackLevel(), Locale.of(submission.language()), task.getEvaluationCriteria());
    }

    /**
     * Evaluates a DFM submission against a textual DFM solution.
     *
     * @param solution    The expected DFM model.
     * @param input       The submitted DFM model.
     * @param maxPoints   The maximum number of points.
     * @param mode        The submission mode.
     * @param feedbackLevel The requested feedback level.
     * @param locale      The feedback locale.
     * @return The grading result.
     */
    public GradingDto evaluateDfm(String solution, String input, BigDecimal maxPoints,
                                  SubmissionMode mode, int feedbackLevel, Locale locale) {
        return evaluateDfm(solution, input, maxPoints, mode, feedbackLevel, locale, List.of());
    }

    public GradingDto evaluateDfm(String solution, String input, BigDecimal maxPoints,
                                  SubmissionMode mode, int feedbackLevel, Locale locale,
                                  List<DfmEvaluationCriterion> evaluationCriteria) {
        List<CriterionDto> criteria = new ArrayList<>();
        var expected = parser.parse(solution);
        List<AbstractElement> actual = null;
        DfmParseException parseError = null;
        try {
            actual = parser.parse(input);
        } catch (DfmParseException ex) {
            parseError = ex;
        }

        boolean valid = parseError == null;
        boolean run = mode == SubmissionMode.RUN;
        var details = new DfmFeedback(messageSource, locale, run && feedbackLevel > 0 ? 1 : feedbackLevel, expected);
        String syntax;
        if (valid) {
            syntax = messageSource.getMessage("criterium.syntax.valid.dfm", null, locale);
        } else if (feedbackLevel == 0) {
            syntax = messageSource.getMessage("criterium.syntax.invalid.dfm", null, locale);
        } else {
            syntax = details.syntax(parseError);
        }
        criteria.add(new CriterionDto(
            messageSource.getMessage("criterium.syntax", null, locale),
            null, valid, syntax));

        boolean correct = valid && modelsEqual(expected, actual);
        BigDecimal points = BigDecimal.ZERO;
        boolean showCriteria = mode == SubmissionMode.DIAGNOSE && feedbackLevel > 0;
        if (valid && !run && !evaluationCriteria.isEmpty()) {
            // criteria only check what they describe, so invented elements are detected by their names
            var unknown = new LinkedHashSet<>(names(actual));
            unknown.removeAll(names(expected));
            points = evaluateCriteria(evaluationCriteria, expected, actual, unknown, criteria, showCriteria, locale,
                details);
            correct = points.compareTo(maxPoints) == 0;
        }
        if (valid) {
            criteria.add(new CriterionDto(
                messageSource.getMessage("criterium.visualization", null, locale), null, true,
                generateImage(actual, locale)));
        }
        String feedback;
        switch (mode) {
            case RUN -> feedback = feedbackLevel == 0 ? ""
                : messageSource.getMessage("input", new Object[]{HtmlUtils.htmlEscape(input)}, locale);
            case DIAGNOSE, SUBMIT -> {
                feedback = feedbackLevel == 0 ? "" : messageSource.getMessage(correct ? "correct" : "incorrect", null, locale);
                if (correct) {
                    points = maxPoints;
                }
                if (showCriteria && valid && evaluationCriteria.isEmpty()) {
                    criteria.add(new CriterionDto(
                        messageSource.getMessage("criterium.value", null, locale),
                        correct ? maxPoints : BigDecimal.ZERO,
                        correct,
                        messageSource.getMessage(correct ? "criterium.value.equals.dfm" : "criterium.value.different.dfm", null, locale)
                            + (correct ? "" : details.compare(actual, expected, expected, false, false))));
                }
            }
            default -> throw new IllegalStateException("Unexpected value: " + mode);
        }
        return new GradingDto(maxPoints, points, feedback, criteria);
    }

    // The feedback is shown as HTML and the messages contain names from the submission.
    private static String formatErrors(DfmParseException exception, Locale locale) {
        return exception.getErrors().stream()
            .map(error -> HtmlUtils.htmlEscape(error.toString(locale)))
            .collect(Collectors.joining("<br>"));
    }

    private String generateImage(List<AbstractElement> elements, Locale locale) {
        try {
            var png = visualizationService.renderPng(elements);
            return "<img src=\"data:image/png;base64," + Base64.getEncoder().encodeToString(png)
                + "\" alt=\"" + HtmlUtils.htmlEscape(messageSource.getMessage("criterium.visualization.alt", null, locale))
                + "\">";
        } catch (RuntimeException | LinkageError ex) {
            LOG.error("Could not generate DFM diagram", ex);
            return "<p>" + HtmlUtils.htmlEscape(messageSource.getMessage("criterium.visualization.error", null, locale)) + "</p>";
        }
    }

    // the names of all facts, fields, dimensions, hierarchies and levels
    private static Set<String> names(List<? extends AbstractElement> elements) {
        var names = new LinkedHashSet<String>();
        for (var element : elements) {
            names.add(element.getName());
            if (element instanceof FactElement fact) {
                names.addAll(fact.getMeasures());
                names.addAll(fact.getDescriptives());
                names.addAll(names(fact.getDimensions()));
                continue;
            }
            for (var chain : DfmFragments.chains(element)) {
                for (var level = chain.getHead(); level != null; level = level.getNextLevel()) {
                    names.add(level.getName());
                }
            }
        }
        return names;
    }

    private BigDecimal evaluateCriteria(List<DfmEvaluationCriterion> evaluationCriteria,
                                        List<AbstractElement> solution,
                                        List<AbstractElement> actual, Set<String> unknownNames,
                                        List<CriterionDto> result,
                                        boolean showResults, Locale locale, DfmFeedback details) {
        BigDecimal points = BigDecimal.ZERO;
        for (var criterion : evaluationCriteria) {
            boolean passed = false;
            String feedback;
            try {
                var expected = parser.parseFragment(criterion.getSubtree());
                // a declaration that another element of the subtree refers to only makes the reference
                // resolvable; its content is checked by a criterion of its own
                var referenced = referencedHierarchies(expected);
                var failed = expected.stream()
                    .filter(element -> !(element instanceof HierarchyDefinitionElement
                        && referenced.contains(DfmNames.key(element.getName()))))
                    .filter(element ->
                        !findElement(element, actual)
                            .map(candidate -> matches(candidate, element, criterion.isPartialSolution(),
                                criterion.isAllowIncorrectFactClass(), solution))
                            .orElse(false)).toList();
                passed = unknownNames.isEmpty() && failed.isEmpty();
                feedback = messageSource.getMessage(
                    passed ? "criterium.evaluation.passed" : "criterium.evaluation.notMet", null, locale);
                if (!passed) {
                    feedback += details.compare(actual, failed, expected, true, criterion.isPartialSolution());
                }
            } catch (DfmParseException ex) {
                feedback = formatErrors(ex, locale);
            }
            if (passed) {
                points = points.add(criterion.getPoints());
            }
            if (showResults) {
                result.add(new CriterionDto(criterion.getName(),
                    passed ? criterion.getPoints() : BigDecimal.ZERO, passed, feedback));
            }
        }
        return points;
    }

    private boolean matches(AbstractElement actual, AbstractElement expected,
                            boolean partialSolution, boolean allowIncorrectFactClass,
                            List<AbstractElement> solution) {
        if (!DfmNames.same(actual.getName(), expected.getName())) {
            return false;
        }
        if (actual instanceof FactElement actualFact && expected instanceof FactElement expectedFact) {
            if (allowIncorrectFactClass && DfmNames.same(actualFact.getName(), expectedFact.getName())) {
                return true;
            }
            if (!expectedFact.structurallyEqualsWithoutDimensions(actualFact)) {
                return false;
            }
            if (partialSolution && expectedFact.getDimensions().isEmpty()) {
                return true;
            }
            return actualFact.containsMatchingDimensionConnections(expectedFact,
                (actualDimension, expectedDimension) ->
                    matches(actualDimension, expectedDimension, partialSolution, allowIncorrectFactClass, solution));
        }

        if (actual instanceof DimensionElement actualDimension && expected instanceof DimensionElement expectedDimension) {
            return partialSolution
                ? matchesPartially(actualDimension, expectedDimension, solution)
                : actualDimension.structurallyEquals(expectedDimension);
        }
        if (actual instanceof HierarchyDefinitionElement actualDefinition
            && expected instanceof HierarchyDefinitionElement expectedDefinition) {
            return partialSolution
                ? matchesPartially(actualDefinition, expectedDefinition, solution)
                : actualDefinition.structurallyEquals(expectedDefinition);
        }
        return !partialSolution && expected.structurallyEquals(actual);
    }

    // chains may be missing, but every submitted chain has to be part of the solution
    private boolean matchesPartially(AbstractElement actual, AbstractElement expected, List<AbstractElement> solution) {
        var allowed = new ArrayList<>(DfmFragments.chains(expected));
        findElement(expected, solution).ifPresent(element -> allowed.addAll(DfmFragments.chains(element)));
        var submitted = DfmFragments.chains(actual);
        return submitted.stream().allMatch(chain -> allowed.stream().anyMatch(chain::structurallyEquals))
            && DfmFragments.chains(expected).stream()
            .anyMatch(chain -> submitted.stream().anyMatch(chain::structurallyEquals));
    }

    private java.util.Set<String> referencedHierarchies(List<AbstractElement> elements) {
        var names = new java.util.HashSet<String>();
        for (var element : elements) {
            collectReferencedHierarchies(element, names);
        }
        return names;
    }

    private void collectReferencedHierarchies(AbstractElement element, java.util.Set<String> names) {
        List<Hierarchy> chains = List.of();
        if (element instanceof FactElement fact) {
            fact.getDimensions().forEach(dimension -> collectReferencedHierarchies(dimension, names));
        } else if (element instanceof DimensionElement dimension) {
            chains = dimension.getHierarchies();
        } else if (element instanceof HierarchyDefinitionElement definition) {
            chains = definition.getHierarchies();
        }
        for (var chain : chains) {
            for (var level = chain.getHead(); level != null; level = level.getNextLevel()) {
                if (level.getLevelType().isReference()) {
                    names.add(DfmNames.key(level.getName()));
                }
            }
        }
    }

    // elements of different kinds may share a name, e.g. "dimension city" and "hierarchy city"
    private java.util.Optional<AbstractElement> findElement(AbstractElement expected, List<AbstractElement> elements) {
        for (var element : elements) {
            if (DfmNames.same(element.getName(), expected.getName())
                && element.getElementType() == expected.getElementType()) {
                return java.util.Optional.of(element);
            }
            if (element instanceof FactElement fact) {
                var nested = findElement(expected, new ArrayList<>(fact.getDimensions()));
                if (nested.isPresent()) {
                    return nested;
                }
            }
        }
        return java.util.Optional.empty();
    }

    private boolean modelsEqual(List<AbstractElement> expected, List<AbstractElement> actual) {
        // hierarchy declarations are compared by name, independent of their order
        var expectedDefinitions = expected.stream().filter(HierarchyDefinitionElement.class::isInstance).toList();
        var actualDefinitions = actual.stream().filter(HierarchyDefinitionElement.class::isInstance).toList();
        if (expectedDefinitions.size() != actualDefinitions.size() || !expectedDefinitions.stream().allMatch(
            definition -> actualDefinitions.stream().anyMatch(definition::structurallyEquals))) {
            return false;
        }

        var expectedOthers = expected.stream().filter(element -> !(element instanceof HierarchyDefinitionElement)).toList();
        var actualOthers = actual.stream().filter(element -> !(element instanceof HierarchyDefinitionElement)).toList();
        if (expectedOthers.size() != actualOthers.size()) {
            return false;
        }
        for (int i = 0; i < expectedOthers.size(); i++) {
            var expectedElement = expectedOthers.get(i);
            var actualElement = actualOthers.get(i);
            if (expectedElement instanceof FactElement expectedFact && actualElement instanceof FactElement actualFact
                && expectedFact.getDimensions().size() != actualFact.getDimensions().size()) {
                return false;
            }
            if (!matches(actualElement, expectedElement, false, false, expected)) {
                return false;
            }
        }
        return true;
    }
}
