package com.devflow.dto;

import com.devflow.entity.FindingStatus;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * Body of {@code PATCH /api/reviews/findings/{id}}.
 *
 * <p>Only the status is editable. A finding's text, severity and location are the
 * analyser's output, not a user's opinion - the point of the workflow is to record what
 * a human decided about the finding, without letting them rewrite what was found.
 */
@Data
public class UpdateFindingStatusRequest {

    /**
     * Required. {@code OPEN} is allowed too, so a decision can be reversed.
     *
     * <p>{@code FALSE_POSITIVE} is the one that matters: heuristics are wrong sometimes,
     * and a tool with no way to say so gets ignored wholesale rather than corrected.
     */
    @NotNull(message = "A status is required")
    private FindingStatus status;
}
