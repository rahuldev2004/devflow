package com.devflow.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Which sign-in methods this deployment actually supports.
 *
 * <p>Exists so the login screen can hide the "Continue with GitHub" button in demo
 * mode. The alternative - always showing it - produces a button that returns 401,
 * which reads as a broken application rather than an unconfigured one.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AuthProvidersResponse {

    /** True when a GitHub OAuth app is configured. */
    private boolean githubOAuthEnabled;

    /**
     * Where to send the browser to start a GitHub login, relative to the API host.
     * Supplied by the server so the frontend does not hardcode a Spring Security
     * path that could change with the registration id.
     */
    private String githubAuthorizeUrl;

    /** True when analysis runs against real GitHub data rather than bundled fixtures. */
    private boolean liveGitHub;

    /** True when AI reviews come from a model rather than the heuristic engine. */
    private boolean liveAi;
}
