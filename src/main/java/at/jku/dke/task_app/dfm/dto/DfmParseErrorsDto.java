package at.jku.dke.task_app.dfm.dto;

import java.util.List;

/**
 * DTO for the errors of a DFM model that could not be parsed.
 *
 * @param errors The errors in the order of their position; never empty.
 */
public record DfmParseErrorsDto(List<DfmParseErrorDto> errors) {
}
