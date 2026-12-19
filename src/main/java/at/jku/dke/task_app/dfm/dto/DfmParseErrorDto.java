package at.jku.dke.task_app.dfm.dto;

/**
 * DTO for a single error of a DFM model.
 *
 * @param message The error message without the position.
 * @param line    The line of the error or {@code null} if unknown.
 * @param column  The column of the error or {@code null} if unknown.
 * @param code Language-independent diagnostic identifier.
 * @param endLine Exclusive end line, if known.
 * @param endColumn Exclusive end column, if known.
 * @param sourceFragment Affected part of the submission, if available.
 * @param suggestedCorrection Local syntax repair, if unambiguous.
 */
public record DfmParseErrorDto(String message, Integer line, Integer column, String code,
                               Integer endLine, Integer endColumn, String sourceFragment, String suggestedCorrection) {
}
