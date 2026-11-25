package com.stride.payout.provider.spi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class PayoutMethodRegistryTest {
    @Test
    void selectsHandlerByProviderAndMethodIgnoringCase() {
        PayoutMethodHandler safaricom = handler("SAF_KE", "mobile_money");
        PayoutMethodHandler another = handler("OTHER_KE", "mobile_money");
        PayoutMethodRegistry registry = new PayoutMethodRegistry(List.of(safaricom, another));

        assertThat(registry.require("SAF_KE", "MOBILE_MONEY")).isSameAs(safaricom);
        assertThat(registry.require("OTHER_KE", "mobile_money")).isSameAs(another);
        assertThatThrownBy(() -> registry.require("UNKNOWN", "mobile_money"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsDuplicateProviderMethodRegistration() {
        assertThatThrownBy(() -> new PayoutMethodRegistry(List.of(
                handler("SAF_KE", "mpesa"), handler("SAF_KE", "MPESA"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("duplicate payout method handler");
    }

    private PayoutMethodHandler handler(String providerCode, String method) {
        PayoutMethodHandler handler = mock(PayoutMethodHandler.class);
        when(handler.providerCode()).thenReturn(providerCode);
        when(handler.supportedMethods()).thenReturn(Set.of(method));
        return handler;
    }
}
