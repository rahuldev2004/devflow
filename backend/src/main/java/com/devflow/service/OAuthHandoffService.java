package com.devflow.service;

import com.devflow.config.OAuth2Properties;
import com.devflow.exception.ApiException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Hands a freshly minted JWT from the OAuth callback to the frontend without
 * putting it in a URL.
 *
 * <p>The obvious implementation of a GitHub login for a separate single-page app
 * is to redirect to {@code http://localhost:5173/callback?token=<jwt>}. That works,
 * and it also writes a bearer token into browser history, into the
 * {@code Referer} header of the next request the page makes, and into any proxy
 * log in between. So instead the redirect carries a single-use code, valid for
 * {@link OAuth2Properties#getHandoffTtlSeconds()} seconds, which the frontend
 * exchanges for the JWT over a POST body.
 *
 * <p>Storage is an in-process map, which means the codes do not survive a restart
 * and do not work across multiple instances. That is acceptable precisely because
 * they live for under a minute: the mitigation for a lost code is to click the
 * button again. If DevFlow is ever run behind a load balancer without sticky
 * sessions, this is the class to move to Redis - the interface would not change.
 */
@Service
@RequiredArgsConstructor
public class OAuthHandoffService {

    private static final int CODE_BYTES = 32;

    private final OAuth2Properties properties;
    private final SecureRandom random = new SecureRandom();
    private final Map<String, Handoff> pending = new ConcurrentHashMap<>();

    /** Issues a one-time code for an already-authenticated user. */
    public String issue(String email) {
        purgeExpired();

        byte[] bytes = new byte[CODE_BYTES];
        random.nextBytes(bytes);
        String code = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);

        pending.put(code, new Handoff(
                email,
                Instant.now().plus(Duration.ofSeconds(properties.getHandoffTtlSeconds()))
        ));
        return code;
    }

    /**
     * Redeems a code and returns the email it was issued for.
     *
     * <p>{@code remove} rather than {@code get}: the code is consumed even if it
     * turns out to be expired, so a replay cannot keep probing the same value.
     */
    public String redeem(String code) {
        if (code == null || code.isBlank()) {
            throw ApiException.badRequest("Missing sign-in code");
        }
        Handoff handoff = pending.remove(code);
        if (handoff == null || handoff.expiresAt().isBefore(Instant.now())) {
            // One message for both cases - distinguishing "unknown" from "expired"
            // would tell an attacker which codes once existed.
            throw ApiException.unauthorized("This sign-in link has expired. Please try again.");
        }
        return handoff.email();
    }

    /**
     * Drops expired entries. Called on issue rather than on a schedule: the map
     * only grows when someone signs in, so that is exactly when it needs tidying.
     */
    private void purgeExpired() {
        Instant now = Instant.now();
        Iterator<Map.Entry<String, Handoff>> iterator = pending.entrySet().iterator();
        while (iterator.hasNext()) {
            if (iterator.next().getValue().expiresAt().isBefore(now)) {
                iterator.remove();
            }
        }
    }

    private record Handoff(String email, Instant expiresAt) {
    }
}
