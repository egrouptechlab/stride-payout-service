package com.stride.payout.util;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import lombok.experimental.UtilityClass;

/**
 * Produces UTF-8 SHA-256 digests for payout request fingerprints and callback payloads. Digest
 * comparison uses {@link MessageDigest#isEqual(byte[], byte[])} for stored replay checks.
 */
@UtilityClass
public class DigestUtils {
    public byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 unavailable", exception);
        }
    }

    public boolean matches(byte[] left, byte[] right) {
        return left != null && right != null && MessageDigest.isEqual(left, right);
    }
}
