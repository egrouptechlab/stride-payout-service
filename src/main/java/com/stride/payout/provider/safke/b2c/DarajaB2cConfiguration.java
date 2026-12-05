package com.stride.payout.provider.safke.b2c;

import com.stride.payout.provider.safke.config.DarajaB2cConfig;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class DarajaB2cConfiguration {
    @Bean
    DarajaB2cAccountResolver darajaB2cAccountResolver(DarajaB2cConfig properties) {
        if (properties.isB2cEnabled()) properties.validateEnabled();
        return source -> {
            var configured = properties.findByShortcode(source);
            if (configured == null) throw new IllegalArgumentException("no Daraja account configured for source");
            return new DarajaB2cAccount(configured);
        };
    }

    @Bean
    DarajaB2cGateway darajaB2cGateway(DarajaB2cConfig properties, Clock clock) {
        return new HttpDarajaB2cGateway(properties, clock);
    }

    @Bean
    DarajaB2cProvider darajaB2cProvider(DarajaB2cConfig properties, DarajaB2cAccountResolver accounts,
                                        DarajaB2cPayloadFactory payloads, DarajaB2cGateway gateway) {
        return new DarajaB2cProvider(accounts, payloads, gateway, properties.isB2cEnabled(),
                properties.isReversalEnabled());
    }
}
