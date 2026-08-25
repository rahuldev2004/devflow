package com.devflow.security;

import com.devflow.config.GitHubProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The webhook signature check, which is the only thing standing between
 * {@code POST /api/webhooks/github} and anyone on the internet.
 *
 * <p>The endpoint has to be publicly reachable for GitHub to reach it, and it takes a
 * body that says "this pull request changed, go and analyse it". Every test here is a
 * property that has to hold or that sentence becomes something a stranger can say.
 *
 * <p>The first test is deliberately not a round trip. Signing a payload and then checking
 * the signature only proves the class agrees with itself, and it would pass just as
 * happily if the algorithm were MD5 or the key were ignored. The vector is GitHub's own
 * published example, so what is being asserted is that this implementation computes the
 * same bytes GitHub does - which is the actual requirement.
 */
class WebhookSignatureVerifierTest {

    /** From GitHub's webhook documentation, with its published expected digest. */
    private static final String DOC_SECRET = "It's a Secret to Everybody";
    private static final byte[] DOC_PAYLOAD = "Hello, World!".getBytes(StandardCharsets.UTF_8);
    private static final String DOC_SIGNATURE =
            "sha256=757107ea0eb2509fc211221cce984b8a37570b6d7586c22c46f4379c8b043e17";

    private static WebhookSignatureVerifier verifierWith(String secret) {
        GitHubProperties properties = new GitHubProperties();
        properties.setWebhookSecret(secret);
        return new WebhookSignatureVerifier(properties);
    }

    @Test
    @DisplayName("matches GitHub's published test vector")
    void acceptsTheDocumentedVector() {
        assertTrue(verifierWith(DOC_SECRET).isValid(DOC_PAYLOAD, DOC_SIGNATURE));
    }

    @Test
    @DisplayName("sign() produces exactly the header GitHub would send")
    void signProducesTheDocumentedHeader() {
        // The demo endpoint signs its own simulated deliveries with this method so that
        // the demo goes through the real verification path. If it drifted from isValid the
        // demo would still work, and would be proving nothing.
        assertEquals(DOC_SIGNATURE, verifierWith(DOC_SECRET).sign(DOC_PAYLOAD));
    }

    @Test
    @DisplayName("one changed byte in the body invalidates the signature")
    void rejectsATamperedPayload() {
        byte[] tampered = "Hello, World?".getBytes(StandardCharsets.UTF_8);
        assertFalse(verifierWith(DOC_SECRET).isValid(tampered, DOC_SIGNATURE));
    }

    @Test
    @DisplayName("a signature from a different secret is rejected")
    void rejectsAnotherSecretsSignature() {
        // The whole point: a well-formed signature over the exact payload, which is what
        // an attacker who has read the source but not the secret can produce.
        String forged = verifierWith("not-the-configured-secret").sign(DOC_PAYLOAD);
        assertFalse(verifierWith(DOC_SECRET).isValid(DOC_PAYLOAD, forged));
    }

    @Test
    @DisplayName("a missing or malformed header is rejected, not waved through")
    void rejectsMissingAndMalformedHeaders() {
        WebhookSignatureVerifier verifier = verifierWith(DOC_SECRET);
        String bare = DOC_SIGNATURE.substring("sha256=".length());

        assertFalse(verifier.isValid(DOC_PAYLOAD, null), "absent header");
        assertFalse(verifier.isValid(DOC_PAYLOAD, ""), "empty header");
        assertFalse(verifier.isValid(DOC_PAYLOAD, bare), "correct digest, no sha256= prefix");
        assertFalse(verifier.isValid(DOC_PAYLOAD, "sha1=" + bare), "the superseded algorithm");
    }

    @Test
    @DisplayName("a non-hex signature is rejected rather than throwing")
    void rejectsNonHexWithoutThrowing() {
        // HexFormat.parseHex throws on bad input, and an exception escaping here would be
        // a 500 on an endpoint anyone can post to - which turns a rejected delivery into a
        // way of filling the error log.
        WebhookSignatureVerifier verifier = verifierWith(DOC_SECRET);

        assertFalse(verifier.isValid(DOC_PAYLOAD, "sha256=nothexatall"));
        assertFalse(verifier.isValid(DOC_PAYLOAD, "sha256=abc"), "odd number of hex digits");
        assertFalse(verifier.isValid(DOC_PAYLOAD, "sha256="), "prefix and nothing else");
    }

    @Test
    @DisplayName("an unconfigured secret rejects everything")
    void rejectsEverythingWhenNoSecretIsConfigured() {
        // The failure mode this guards against is a deployment that forgot the secret and
        // therefore accepts every delivery, which is worse than one that accepts none: the
        // broken one looks like it is working.
        WebhookSignatureVerifier verifier = verifierWith("");

        assertFalse(verifier.isValid(DOC_PAYLOAD, DOC_SIGNATURE));
        assertFalse(verifier.isValid(DOC_PAYLOAD, null));
    }

    @Test
    @DisplayName("an empty body is signed and verified like any other")
    void handlesAnEmptyBody() {
        // Not a hypothetical: a stripped or truncated request arrives as zero bytes, and
        // Mac.doFinal over an empty array is perfectly well defined. The check should
        // decide it on the signature, not fall over on the length.
        WebhookSignatureVerifier verifier = verifierWith(DOC_SECRET);
        byte[] empty = new byte[0];

        assertTrue(verifier.isValid(empty, verifier.sign(empty)));
        assertFalse(verifier.isValid(empty, DOC_SIGNATURE));
    }
}
