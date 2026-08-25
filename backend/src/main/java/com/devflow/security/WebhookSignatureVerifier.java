package com.devflow.security;

import com.devflow.config.GitHubProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;

/**
 * Verifies GitHub's {@code X-Hub-Signature-256} header (blueprint section 7).
 *
 * <p>The webhook endpoint has to be publicly reachable, so this signature is the
 * only thing that distinguishes a real delivery from anyone on the internet posting
 * a JSON body that says a pull request was opened. Getting it wrong means an
 * attacker can make DevFlow analyse arbitrary repositories on demand.
 *
 * <p>Three details matter:
 *
 * <ul>
 *   <li>The HMAC is computed over the <em>raw bytes</em> of the body. Parsing the
 *       JSON and re-serialising it changes key order and whitespace, and the
 *       signature no longer matches.</li>
 *   <li>The comparison uses {@link MessageDigest#isEqual}, which does not return
 *       early on the first differing byte. {@code String.equals} does, and the
 *       timing difference is enough to recover a valid signature byte by byte.</li>
 *   <li>A missing secret rejects everything. Treating "not configured" as "accept
 *       all" is how an unauthenticated endpoint ends up in production.</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WebhookSignatureVerifier {

    private static final String ALGORITHM = "HmacSHA256";
    private static final String PREFIX = "sha256=";

    private final GitHubProperties properties;

    /**
     * @param payload   raw request body, exactly as received
     * @param signature the {@code X-Hub-Signature-256} header, or null if absent
     * @return true only if the header is present, well-formed, and matches
     */
    public boolean isValid(byte[] payload, String signature) {
        if (!properties.isWebhookSecretConfigured()) {
            log.error("Rejecting webhook delivery: devflow.github.webhook-secret is not set");
            return false;
        }
        if (signature == null || !signature.startsWith(PREFIX)) {
            log.warn("Rejecting webhook delivery: missing or malformed X-Hub-Signature-256");
            return false;
        }

        byte[] expected = hmac(payload, properties.getWebhookSecret());
        byte[] provided;
        try {
            provided = HexFormat.of().parseHex(signature.substring(PREFIX.length()));
        } catch (IllegalArgumentException e) {
            log.warn("Rejecting webhook delivery: signature is not valid hex");
            return false;
        }

        boolean valid = MessageDigest.isEqual(expected, provided);
        if (!valid) {
            log.warn("Rejecting webhook delivery: signature mismatch ({} bytes of payload)", payload.length);
        }
        return valid;
    }

    /**
     * Produces the header value GitHub would send for this payload. Used by the demo
     * endpoint to sign its own simulated deliveries, so that the demo exercises the
     * real verification path instead of bypassing it.
     */
    public String sign(byte[] payload) {
        return PREFIX + HexFormat.of().formatHex(hmac(payload, properties.getWebhookSecret()));
    }

    private byte[] hmac(byte[] payload, String secret) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), ALGORITHM));
            return mac.doFinal(payload);
        } catch (GeneralSecurityException e) {
            // HmacSHA256 is required of every JVM, so this cannot happen from a
            // missing algorithm - it would mean a malformed key.
            throw new IllegalStateException("Cannot compute webhook signature", e);
        }
    }
}
