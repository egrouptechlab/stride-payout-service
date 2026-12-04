package com.stride.payout.provider.spi;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Routes each provider code and method alias to exactly one {@link PayoutMethodHandler}, like the
 * other registries in the platform. A duplicate or blank registration is a misconfigured
 * application and stops it starting; an unsupported provider and method pair is the caller's input
 * and is refused by {@link #require} with {@link IllegalArgumentException} (a 400) before the payout
 * is persisted. Method names are matched without case sensitivity; provider codes are matched exactly.
 */
@Component
public class PayoutMethodRegistry {
    private final Map<String, Map<String, PayoutMethodHandler>> handlers;

    public PayoutMethodRegistry(List<PayoutMethodHandler> configuredHandlers) {
        Map<String, Map<String, PayoutMethodHandler>> byProvider = new HashMap<>();
        for (PayoutMethodHandler handler : configuredHandlers) {
            String providerCode = required(handler.providerCode(), "provider code");
            if (handler.supportedMethods() == null || handler.supportedMethods().isEmpty()) {
                throw new IllegalStateException("payout method handler requires a method");
            }
            Map<String, PayoutMethodHandler> byMethod = byProvider.computeIfAbsent(providerCode, ignored -> new HashMap<>());
            for (String method : handler.supportedMethods()) {
                String key = required(method, "payout method").toLowerCase(Locale.ROOT);
                if (byMethod.putIfAbsent(key, handler) != null) {
                    throw new IllegalStateException("duplicate payout method handler: " + providerCode + "/" + key);
                }
            }
        }
        Map<String, Map<String, PayoutMethodHandler>> immutable = new HashMap<>();
        byProvider.forEach((provider, methods) -> immutable.put(provider, Map.copyOf(methods)));
        handlers = Map.copyOf(immutable);
    }

    /**
     * Resolves the handler for a provider code and method name.
     *
     * @throws IllegalArgumentException if the provider does not support the method (unsupported input)
     */
    public PayoutMethodHandler require(String providerCode, String method) {
        Map<String, PayoutMethodHandler> methods = handlers.get(providerCode);
        PayoutMethodHandler handler = methods == null || method == null ? null : methods.get(method.toLowerCase(Locale.ROOT));
        if (handler == null) {
            throw new IllegalArgumentException("unsupported payout method for provider: " + providerCode);
        }
        return handler;
    }

    private String required(String value, String field) {
        if (value == null || value.isBlank()) throw new IllegalStateException(field + " is required");
        return value;
    }
}
