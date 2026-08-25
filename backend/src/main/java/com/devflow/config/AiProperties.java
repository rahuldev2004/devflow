package com.devflow.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * AI reviewer settings ({@code devflow.ai}, blueprint section 9).
 *
 * <p>Nothing here is required. With no key set, {@code devflow.integrations.ai}
 * stays on {@code heuristic} and DevFlow generates its review from its own rule
 * knowledge - which is the default precisely so the application runs with no
 * credentials at all.
 *
 * <p>{@link #apiKey} has no default on purpose. A placeholder default is how a
 * secret ends up in a repository: it looks like configuration, so nobody removes
 * it, and later somebody sets a real value in the same place.
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "devflow.ai")
public class AiProperties {

    /** {@code anthropic} or {@code openai}. Only consulted when the mode is {@code llm}. */
    private String provider = "anthropic";

    /** Empty in demo mode. Read from {@code AI_API_KEY}, never committed. */
    private String apiKey = "";

    private String model = "claude-sonnet-5";

    /**
     * Override for the provider's endpoint. Blank means "work it out from
     * {@link #provider}", which is what anybody who is not proxying wants.
     *
     * <p>Worth having: a team routing model traffic through an internal gateway
     * should not have to fork the client to do it.
     */
    private String baseUrl = "";

    /**
     * How many findings are sent to the model per review.
     *
     * <p>A cap rather than everything, for two reasons that point the same way. The
     * prompt grows with the finding count and so does the bill; and a review that
     * explains three hundred issues is not read by anybody. Worst-first, so the cap
     * drops the findings least worth explaining.
     */
    private int maxFindingsPerReview = 25;

    private int timeoutSeconds = 30;

    /** Ceiling on the response. Enough for a summary plus the capped annotations. */
    private int maxTokens = 4096;

    /**
     * Low on purpose. This is a classification and explanation task, and a creative
     * reviewer is one that invents a line number.
     */
    private double temperature = 0.2;

    /** True when a live call is actually possible. */
    public boolean hasCredential() {
        return apiKey != null && !apiKey.isBlank();
    }

    /**
     * The endpoint to POST to, from the override or the provider name.
     *
     * @throws IllegalStateException on an unknown provider with no explicit base URL,
     *         which is a misconfiguration worth failing on rather than guessing at
     */
    public String resolvedBaseUrl() {
        if (baseUrl != null && !baseUrl.isBlank()) {
            return baseUrl.strip();
        }
        return switch (provider == null ? "" : provider.strip().toLowerCase()) {
            case "anthropic" -> "https://api.anthropic.com";
            case "openai" -> "https://api.openai.com";
            default -> throw new IllegalStateException(
                    "Unknown devflow.ai.provider '" + provider + "' - set devflow.ai.base-url explicitly");
        };
    }

    public boolean isAnthropic() {
        return provider != null && "anthropic".equalsIgnoreCase(provider.strip());
    }
}
