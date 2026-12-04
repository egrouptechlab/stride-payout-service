package com.stride.payout.provider.spi;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Looks up the {@link PayoutProvider} for a provider code, as the other provider registries in the
 * platform do. A blank or duplicate code is a misconfigured application and stops it starting, so
 * routing never depends on Spring bean order. A code with no provider is the caller's input being
 * unsupported: {@link #require} refuses it with {@link IllegalArgumentException}, which the API
 * answers as a 400, before anything is submitted. There is no fallback to another provider.
 */
@Component
public class PayoutProviderRegistry {
    private final Map<String, PayoutProvider> providers;

    public PayoutProviderRegistry(List<PayoutProvider> configuredProviders) {
        Map<String, PayoutProvider> byCode = new HashMap<>();
        for (PayoutProvider provider : configuredProviders) {
            if (provider.providerCode() == null || provider.providerCode().isBlank()) {
                throw new IllegalStateException("payout provider code is required");
            }
            if (byCode.putIfAbsent(provider.providerCode(), provider) != null) {
                throw new IllegalStateException("duplicate payout provider code: " + provider.providerCode());
            }
        }
        providers = Map.copyOf(byCode);
    }

    /**
     * Resolves an exact provider code.
     *
     * @throws IllegalArgumentException if no provider is registered for the code (unsupported input)
     */
    public PayoutProvider require(String code) {
        PayoutProvider provider = providers.get(code);
        if (provider == null) throw new IllegalArgumentException("unsupported payout provider: " + code);
        return provider;
    }
}
