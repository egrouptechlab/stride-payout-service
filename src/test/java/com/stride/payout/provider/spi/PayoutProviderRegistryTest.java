package com.stride.payout.provider.spi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class PayoutProviderRegistryTest {
    @Test
    void resolvesConfiguredProviderAndRejectsDuplicates() {
        PayoutProvider provider = stub("SAF_KE");
        assertThat(new PayoutProviderRegistry(List.of(provider)).require("SAF_KE")).isSameAs(provider);
        assertThatThrownBy(() -> new PayoutProviderRegistry(List.of(provider, stub("SAF_KE"))))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("duplicate");
        assertThatThrownBy(() -> new PayoutProviderRegistry(List.of(provider)).require("UNKNOWN"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void commandRequiresWholeMoneyAndNeverPrintsRecipient() {
        PayoutProviderRequest command = command();
        command.setAmount(new BigDecimal("10.50"));
        assertThatThrownBy(command::validate).isInstanceOf(IllegalArgumentException.class);
        command.setAmount(new BigDecimal("10.00"));
        command.validate();
        assertThat(command.toString()).doesNotContain("254700000001");
    }

    private PayoutProvider stub(String code) {
        return new PayoutProvider() {
            @Override public String code() { return code; }
            @Override public ProviderDispatchResult dispatch(PayoutProviderRequest command) {
                return new UncertainPayout("not configured");
            }
        };
    }

    private PayoutProviderRequest command() {
        var command = new PayoutProviderRequest();
        command.setPayoutId(1);
        command.setOriginReference("request-1");
        command.setSourceIdentifier("1234");
        command.setRecipientIdentifier("254700000001");
        command.setAmount(new BigDecimal("10.00"));
        command.setCurrency("KES");
        command.setPurpose("BUSINESS");
        command.setReference("ref");
        return command;
    }
}
