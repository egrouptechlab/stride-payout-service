package com.stride.shared.config.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import lombok.experimental.UtilityClass;

/**
 * Compares a caller-supplied shared secret against its configured value in constant time, so a
 * wrong guess can't be timed to learn how much of it matched. Either side being {@code null}
 * (header absent) never matches.
 */
@UtilityClass
public class ConstantTimeTokens {

    public boolean match(String provided, String expected) {
        return provided != null && expected != null
                && MessageDigest.isEqual(provided.getBytes(StandardCharsets.UTF_8),
                        expected.getBytes(StandardCharsets.UTF_8));
    }
}
