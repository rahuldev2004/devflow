package com.devflow.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings for the browser side of the GitHub OAuth handoff
 * ({@code devflow.oauth2}).
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "devflow.oauth2")
public class OAuth2Properties {

    /**
     * Where the browser is sent once GitHub has authenticated the user. The
     * frontend route there exchanges the one-time code for a JWT.
     */
    private String frontendRedirectUri = "http://localhost:5173/oauth/callback";

    /**
     * How long a handoff code stays valid. It is redeemed within a few hundred
     * milliseconds of being issued, so this is generous already; a longer window
     * only widens the period in which a leaked redirect URL is useful.
     */
    private int handoffTtlSeconds = 60;
}
