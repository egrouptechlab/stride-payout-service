package com.stride.payout.provider.safke.b2c;

import com.stride.payout.provider.http.ProviderOutboundCallRecorder;
import com.stride.payout.provider.safke.config.DarajaB2cConfig;
import com.stride.payout.provider.safke.reversal.DarajaReversalGateway;
import com.stride.payout.provider.safke.reversal.DarajaReversalPayloadFactory;
import com.stride.payout.provider.safke.reversal.HttpDarajaReversalGateway;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class DarajaB2cConfiguration {
    @Bean
    DarajaB2cAccountResolver darajaB2cAccountResolver(DarajaB2cConfig properties) {
        if (properties.isB2cEnabled() || properties.isReversalEnabled()) properties.validateEnabled();
        return source -> {
            var configured = properties.findByShortcode(source);
            if (configured == null) throw new IllegalArgumentException("no Daraja account configured for source");
            return new DarajaB2cAccount(configured);
        };
    }

    @Bean
    DarajaB2cGateway darajaB2cGateway(DarajaB2cConfig properties, Clock clock, ProviderOutboundCallRecorder recorder) {
        return new HttpDarajaB2cGateway(properties, clock, recorder);
    }

    @Bean
    DarajaReversalGateway darajaReversalGateway(DarajaB2cConfig properties, Clock clock,
            ProviderOutboundCallRecorder recorder) {
        return new HttpDarajaReversalGateway(properties, clock, recorder);
    }

    @Bean
    DarajaB2cProvider darajaB2cProvider(DarajaB2cConfig properties, DarajaB2cAccountResolver accounts,
                                        DarajaB2cPayloadFactory payloads, DarajaB2cGateway gateway,
                                        DarajaReversalPayloadFactory reversalPayloads,
                                        DarajaReversalGateway reversalGateway) {
        return new DarajaB2cProvider(accounts, payloads, gateway, reversalPayloads, reversalGateway,
                properties.isB2cEnabled(), properties.isReversalEnabled());
    }
}
