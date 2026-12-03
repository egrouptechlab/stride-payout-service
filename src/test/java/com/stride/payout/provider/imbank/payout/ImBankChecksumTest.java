package com.stride.payout.provider.imbank.payout;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class ImBankChecksumTest {
    @Nested
    @DisplayName("The request checksum matches the value produced by I&M's reference Node implementation")
    class Checksum {
        /** Expected value produced by ReliPay's Node imbankChecksum for the same parts and test key. */
        @Test
        void matchesTheNodeImplementation() {
            String publicKey = "MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEAt9DJa7Ni6ZEwmSCpGF/BEbAB5WP9cDNn27JWxSSw7hW3zL6NR7PcYUnXLkMjaMUvPExkqnm0fUxOoZbhwHf3AifkHyGaUu6y0ztBZA9ggiHjb96xNqXDtEsYXe5nKx8sdXwCPVOJayIHFIqA7opiBOEusCMOqLtsCqEqN9kbaES7YuVEDCWwS1/ok/bIpo+ApnfCtefikeCzWgpot9VSCXj8KvESoP40qwVC9DpOKOej3NkobEE6y76/hFtsbUyPgEjd16RFyNwcxCjGS2/8eRlMblyh9PxeZTMOxUUa09qTuuVeoAT/gRJ01kQ3zvEvVGxHsf66oAIuLsm3qHHo6wIDAQAB";
            assertThat(ImBankChecksum.of(publicKey, "MpesaPayment", "CH01", "900000000005", "0123456789", "100", "KES"))
                    .isEqualTo("23c864d9bfd9ade2e57fda7bdbc5b69d9e346943fe982e7721816fb2614a91f0");
        }
    }
}
