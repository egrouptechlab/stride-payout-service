package com.stride.payout.provider.spi;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Looks up a provider selected by payout eligibility rules. Duplicate provider codes fail during
 * construction so routing cannot depend on Spring bean order; an unknown code fails before the
 * payout is submitted.
 */
@Component
public class PayoutProviderRegistry {
    private final Map<String, PayoutProvider> providers;

    public PayoutProviderRegistry(List<PayoutProvider> configuredProviders) {
        Map<String, PayoutProvider> byCode = new HashMap<>();
        for (PayoutProvider provider : configuredProviders) {
            if (provider.code() == null || provider.code().isBlank()) {
                throw new IllegalArgumentException("payout provider code is required");
            }
            if (byCode.putIfAbsent(provider.code(), provider) != null) {
                throw new IllegalArgumentException("duplicate payout provider code: " + provider.code());
            }
        }
        providers = Map.copyOf(byCode);
    }

    public PayoutProvider require(String code) {
        PayoutProvider provider = providers.get(code);
        if (provider == null) throw new IllegalArgumentException("unsupported payout provider: " + code);
        return provider;
    }
}
