package com.stride.payout.util;

import java.util.Optional;
import lombok.experimental.UtilityClass;

/**
 * Formats payer input as {@code <dialCode><national>}, with no leading {@code +}: providers and
 * stored destinations use the plain-digit MSISDN. Removes non-digits, recognizes an international
 * prefix or local trunk zero, and requires the configured national length. This is format
 * normalization, not mobile-network validation.
 */
@UtilityClass
public class MsisdnNormalizer {

    /**
     * Strips formatting characters and normalizes international, trunk-prefixed, or national input.
     * The caller supplies country rules; this does not verify number ownership or reachability.
     *
     * @param dialCode the numeric country calling code without a leading plus
     * @param nationalNumberLength the required length after removing the calling code or trunk zero
     * @return the formatted number, or empty for null, digit-free, or incompatible-length input
     */
    public Optional<String> normalize(String rawInput, String dialCode, int nationalNumberLength) {
        if (rawInput == null) {
            return Optional.empty();
        }

        boolean hadPlus = rawInput.strip().startsWith("+");
        String digits = rawInput.replaceAll("[^0-9]", "");
        if (digits.isEmpty()) {
            return Optional.empty();
        }

        String national = extractNationalNumber(digits, hadPlus, dialCode, nationalNumberLength);
        if (national == null) {
            return Optional.empty();
        }

        return Optional.of(dialCode + national);
    }

    private String extractNationalNumber(String digits, boolean hadPlus, String dialCode, int nationalNumberLength) {
        if (hadPlus || digits.startsWith(dialCode)) {
            String withoutDialCode = digits.startsWith(dialCode) ? digits.substring(dialCode.length()) : digits;
            if (withoutDialCode.length() == nationalNumberLength) {
                return withoutDialCode;
            }
            return null;
        }

        if (digits.startsWith("0") && digits.length() - 1 == nationalNumberLength) {
            return digits.substring(1);
        }

        if (digits.length() == nationalNumberLength) {
            return digits;
        }

        return null;
    }
}
