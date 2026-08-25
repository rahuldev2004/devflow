package com.devflow.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * Asks DevFlow to behave as if GitHub had just delivered a webhook.
 *
 * <p>The point of the demo endpoint is to make the asynchronous flow visible without a
 * public URL or an ngrok tunnel, so the fields mirror what a real
 * {@code pull_request} payload carries and nothing more.
 */
@Data
public class SimulateWebhookRequest {

    /** {@code owner/name} of a repository already connected to DevFlow. */
    @NotBlank(message = "Repository full name is required")
    private String repositoryFullName;

    @Min(value = 1, message = "Pull request number must be positive")
    private int pullRequestNumber;

    /**
     * {@code synchronize} by default - the action GitHub sends when new commits are
     * pushed to a branch, and the one that drives a re-analysis.
     */
    private String action = "synchronize";
}
