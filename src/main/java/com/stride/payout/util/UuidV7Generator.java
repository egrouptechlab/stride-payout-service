package com.stride.payout.util;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.UUID;
import lombok.experimental.UtilityClass;

/**
 * RFC 9562 UUIDv7 IDs with a 48-bit epoch-millisecond prefix and 74 random bits.
 * Ordering within one millisecond or across clock rollback is not guaranteed.
 */
@UtilityClass
public class UuidV7Generator {

    private static final SecureRandom RANDOM = new SecureRandom();

    /**
     * Generates a UUIDv7 from the current epoch milliseconds and secure random bits.
     *
     * @return a time-prefixed public identifier, without strict within-millisecond ordering
     */
    public UUID generate() {
        long timestampMs = Instant.now().toEpochMilli() & 0xFFFFFFFFFFFFL;
        long randA = RANDOM.nextLong() & 0xFFFL;
        long randB = RANDOM.nextLong() & 0x3FFFFFFFFFFFFFFFL;

        long mostSigBits = (timestampMs << 16) | (0x7L << 12) | randA;
        long leastSigBits = (0x2L << 62) | randB;

        return new UUID(mostSigBits, leastSigBits);
    }
}
