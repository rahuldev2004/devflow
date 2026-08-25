package com.devflow.dto;

import lombok.Data;

/**
 * Body of {@code PATCH /api/repositories/{id}/settings}.
 *
 * <p>Fields are boxed so that omitting one means "leave it alone" rather than
 * "set it to false" - a primitive would silently disable analysis on any request
 * that only meant to change something else.
 */
@Data
public class UpdateRepositorySettingsRequest {

    /** Pause or resume analysis without disconnecting the repository. */
    private Boolean analysisEnabled;
}
