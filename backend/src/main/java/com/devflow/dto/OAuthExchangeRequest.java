package com.devflow.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * Carries the one-time code from the OAuth redirect back to DevFlow.
 *
 * <p>A request body rather than a query parameter, so the code never lands in an
 * access log - see {@code OAuthHandoffService}.
 */
@Data
public class OAuthExchangeRequest {

    @NotBlank(message = "Sign-in code is required")
    private String code;
}
