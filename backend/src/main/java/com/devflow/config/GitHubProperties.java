package com.devflow.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

/**
 * GitHub integration settings, bound from {@code devflow.github.*}.
 *
 * <p>Every value has a working default, so the application starts with no GitHub
 * configuration at all - it just runs against {@code MockGitHubClient} instead.
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "devflow.github")
public class GitHubProperties {

    /** OAuth app client id. Empty means GitHub login is unavailable. */
    private String clientId = "";

    private String clientSecret = "";

    /** Shared secret GitHub signs webhook bodies with (HMAC-SHA256). */
    private String webhookSecret = "";

    private String apiBaseUrl = "https://api.github.com";

    /**
     * Where GitHub should deliver webhooks. Must be publicly reachable for real
     * deliveries - during local development, point it at an ngrok tunnel.
     */
    private String webhookCallbackUrl = "http://localhost:8080/api/webhooks/github";

    /**
     * Personal access token used when the calling user has no GitHub token of
     * their own. Optional; without it, private repositories are unreachable in
     * {@code rest} mode.
     */
    private String token = "";

    /** Per-request timeout for GitHub API calls. */
    private int timeoutSeconds = 15;

    /** True when an OAuth app is configured, i.e. "Login with GitHub" can work. */
    public boolean isOauthConfigured() {
        return StringUtils.hasText(clientId) && StringUtils.hasText(clientSecret);
    }

    /** True when webhook signatures can be verified at all. */
    public boolean isWebhookSecretConfigured() {
        return StringUtils.hasText(webhookSecret);
    }
}
