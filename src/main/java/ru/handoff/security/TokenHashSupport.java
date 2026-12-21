package ru.handoff.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Objects;

/**
 * Cryptographic helpers for generating opaque reset tokens and hashing persisted tokens with SHA-256.
 */
public final class TokenHashSupport {

    private static final int OPAQUE_TOKEN_BYTES = 32;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final HexFormat HEX_FORMAT = HexFormat.of();

    private TokenHashSupport() {
    }

    public static String sha256Hex(String rawToken) {
        Objects.requireNonNull(rawToken, "rawToken must not be null");
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashed = digest.digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return HEX_FORMAT.formatHex(hashed);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm is unavailable", ex);
        }
    }

    public static boolean matchesHash(String rawToken, String expectedHexHash) {
        if (rawToken == null || rawToken.isBlank() || expectedHexHash == null || expectedHexHash.isBlank()) {
            return false;
        }
        String actualHexHash = sha256Hex(rawToken);
        return MessageDigest.isEqual(
                actualHexHash.getBytes(StandardCharsets.UTF_8),
                expectedHexHash.getBytes(StandardCharsets.UTF_8)
        );
    }

    public static String generateOpaqueToken() {
        byte[] bytes = new byte[OPAQUE_TOKEN_BYTES];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
