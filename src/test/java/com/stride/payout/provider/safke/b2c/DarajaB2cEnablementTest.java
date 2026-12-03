package com.stride.payout.provider.safke.b2c;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import com.stride.payout.provider.safke.config.DarajaB2cConfig;
import com.stride.payout.provider.spi.PayoutProviderRequest;
import com.stride.payout.provider.spi.PreDispatchException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class DarajaB2cEnablementTest {
    private final DarajaB2cConfiguration configuration = new DarajaB2cConfiguration();

    private final DarajaB2cAccountResolver accounts = mock(DarajaB2cAccountResolver.class);

    private final DarajaB2cPayloadFactory payloads = mock(DarajaB2cPayloadFactory.class);

    private final DarajaB2cGateway gateway = mock(DarajaB2cGateway.class);

    @Nested
    @DisplayName("Daraja B2C is disabled by default and sends nothing until it is switched on")
    class Switch {
        @Test
        void isDisabledByDefaultAndSendsNothing() {
            var provider = configuration.darajaB2cProvider(new DarajaB2cConfig(), accounts, payloads, gateway);
            assertThat(provider.sendingDisabled()).isTrue();
            assertThatThrownBy(() -> provider.dispatch(new PayoutProviderRequest()))
                    .isInstanceOf(PreDispatchException.class);
            verifyNoInteractions(accounts, payloads, gateway);
        }

        @Test
        void sendsOnlyWhenSwitchedOn() {
            var config = new DarajaB2cConfig();
            config.setB2cEnabled(true);
            assertThat(configuration.darajaB2cProvider(config, accounts, payloads, gateway).sendingDisabled()).isFalse();
        }
    }

    @Nested
    @DisplayName("Daraja account settings are validated only when the provider is enabled")
    class Settings {
        @Test
        void validatesSettingsOnlyWhenEnabled() {
            var config = new DarajaB2cConfig();
            configuration.darajaB2cAccountResolver(config);
            config.setB2cEnabled(true);
            assertThatThrownBy(() -> configuration.darajaB2cAccountResolver(config))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }
}
