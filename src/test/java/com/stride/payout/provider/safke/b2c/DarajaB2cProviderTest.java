package com.stride.payout.provider.safke.b2c;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.stride.payout.enums.PayoutType;
import org.junit.jupiter.api.Test;

class DarajaB2cProviderTest {
    private final DarajaB2cAccountResolver accounts = mock(DarajaB2cAccountResolver.class);
    private final DarajaB2cPayloadFactory payloads = mock(DarajaB2cPayloadFactory.class);
    private final DarajaB2cGateway gateway = mock(DarajaB2cGateway.class);

    @Test
    void sendingDisabledIsIndependentPerType() {
        var enabledForB2cOnly = new DarajaB2cProvider(accounts, payloads, gateway, true, false);
        assertThat(enabledForB2cOnly.sendingDisabled(PayoutType.PAYOUT)).isFalse();
        assertThat(enabledForB2cOnly.sendingDisabled(PayoutType.REVERSAL)).isTrue();

        var enabledForReversalOnly = new DarajaB2cProvider(accounts, payloads, gateway, false, true);
        assertThat(enabledForReversalOnly.sendingDisabled(PayoutType.PAYOUT)).isTrue();
        assertThat(enabledForReversalOnly.sendingDisabled(PayoutType.REVERSAL)).isFalse();
    }
}
