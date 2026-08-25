package com.devflow.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

/**
 * Body of {@code POST /api/repositories/connect} (blueprint section 16).
 *
 * <p>The pattern enforces GitHub's own naming rules before any API call is made,
 * so a typo produces a 400 with a clear message rather than a confusing 404 from
 * GitHub.
 */
@Data
public class ConnectRepositoryRequest {

    @NotBlank(message = "Repository full name is required, e.g. octocat/hello-world")
    @Pattern(
            regexp = "^[A-Za-z0-9](?:[A-Za-z0-9-]{0,38})/[A-Za-z0-9._-]{1,100}$",
            message = "Full name must look like owner/repository"
    )
    private String fullName;

    /** Register a GitHub webhook as part of connecting. Ignored in demo mode. */
    private boolean createWebhook = true;

    /** Import existing open pull requests immediately instead of waiting for a push. */
    private boolean syncPullRequests = true;
}
