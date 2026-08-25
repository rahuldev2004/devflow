package com.devflow.security;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Encrypts the GitHub OAuth tokens DevFlow stores on behalf of its users.
 *
 * <p>A GitHub access token is a bearer credential for someone's repositories. If
 * it sits in a database column in plaintext, a single SQL injection or a leaked
 * backup hands an attacker every connected repository. So it is encrypted at
 * rest with AES-256-GCM, and only decrypted for the duration of an API call.
 *
 * <p>The key is derived from {@code devflow.security.encryption-key} - or, if
 * that is unset, from the JWT secret, so the application still starts with no
 * extra configuration. In production both should be set explicitly and rotated
 * independently; see {@code docs/deployment.md}.
 *
 * <p>Ciphertexts carry a {@code v1:} prefix. Without a version marker, changing
 * the algorithm later would mean guessing the format of every stored row.
 */
@Slf4j
@Component
public class SecretCipher {

    private static final String PREFIX = "v1:";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int IV_BYTES = 12;      // the size GCM is specified for
    private static final int TAG_BITS = 128;

    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    public SecretCipher(
            @Value("${devflow.security.encryption-key:}") String encryptionKey,
            @Value("${devflow.jwt.secret}") String jwtSecret
    ) {
        String material = StringUtils.hasText(encryptionKey) ? encryptionKey : jwtSecret;
        if (!StringUtils.hasText(encryptionKey)) {
            log.info("devflow.security.encryption-key is not set - deriving the token "
                    + "encryption key from the JWT secret. Set it explicitly before deploying.");
        }
        // SHA-256 turns a passphrase of any length into exactly the 32 bytes
        // AES-256 needs. It is not a KDF and deliberately not presented as one:
        // the input is a high-entropy generated secret, not a human password.
        this.key = new SecretKeySpec(sha256(material), "AES");
    }

    /** Returns null for null input, so callers can pass an absent token straight through. */
    public String encrypt(String plaintext) {
        if (plaintext == null) {
            return null;
        }
        try {
            byte[] iv = new byte[IV_BYTES];
            random.nextBytes(iv);

            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            byte[] ciphertext = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));

            // IV is not secret, but it must travel with the ciphertext.
            byte[] combined = new byte[iv.length + ciphertext.length];
            System.arraycopy(iv, 0, combined, 0, iv.length);
            System.arraycopy(ciphertext, 0, combined, iv.length, ciphertext.length);

            return PREFIX + Base64.getEncoder().encodeToString(combined);
        } catch (Exception e) {
            throw new IllegalStateException("Could not encrypt secret", e);
        }
    }

    /**
     * Reverses {@link #encrypt}. Returns null when the value cannot be read -
     * a key rotation leaves old rows undecryptable, and that has to degrade into
     * "reconnect your GitHub account", not a 500.
     */
    public String decrypt(String stored) {
        if (stored == null) {
            return null;
        }
        if (!stored.startsWith(PREFIX)) {
            // Written before encryption existed, or by hand during development.
            log.warn("Stored secret has no version prefix - treating it as plaintext");
            return stored;
        }
        try {
            byte[] combined = Base64.getDecoder().decode(stored.substring(PREFIX.length()));
            if (combined.length <= IV_BYTES) {
                return null;
            }
            byte[] iv = new byte[IV_BYTES];
            System.arraycopy(combined, 0, iv, 0, IV_BYTES);

            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            byte[] plaintext = cipher.doFinal(combined, IV_BYTES, combined.length - IV_BYTES);
            return new String(plaintext, StandardCharsets.UTF_8);
        } catch (Exception e) {
            // GCM authentication failure lands here, which is the point: a
            // tampered ciphertext is refused rather than silently mis-decrypted.
            log.warn("Could not decrypt a stored secret: {}", e.getMessage());
            return null;
        }
    }

    private static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 is required by every JVM but was unavailable", e);
        }
    }
}
