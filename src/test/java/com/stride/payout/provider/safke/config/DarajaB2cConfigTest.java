package com.stride.payout.provider.safke.config;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import org.junit.jupiter.api.Test;

class DarajaB2cConfigTest {
    private DarajaB2cConfig configWithOneAccountMissingReversalUrls() {
        DarajaB2cAccountSettings account = new DarajaB2cAccountSettings();
        account.setShortcode("600000");
        account.setConsumerKey("key");
        account.setConsumerSecret("secret");
        account.setInitiatorName("initiator");
        account.setSecurityCredential("credential");
        account.setResultUrl("https://example.com/result");
        account.setTimeoutUrl("https://example.com/timeout");
        account.setCommandIds(Map.of("BUSINESS", "BusinessPayment"));

        DarajaB2cConfig config = new DarajaB2cConfig();
        config.setBaseUrl("https://sandbox.safaricom.co.ke");
        config.setPaybills(Map.of("payout1", account));
        return config;
    }

    @Test
    void validAccountRequiresReversalCallbackUrlsOnlyWhenReversalIsEnabled() {
        DarajaB2cConfig config = configWithOneAccountMissingReversalUrls();
        config.setReversalEnabled(false);
        assertThatCode(config::validateEnabled).doesNotThrowAnyException();

        config.setReversalEnabled(true);
        assertThatThrownBy(config::validateEnabled).isInstanceOf(IllegalArgumentException.class);
    }
}
