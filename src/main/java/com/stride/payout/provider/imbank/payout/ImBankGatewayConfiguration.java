package com.stride.payout.provider.imbank.payout;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.stride.payout.provider.http.ProviderOutboundCallRecorder;
import com.stride.payout.provider.imbank.config.ImBankConfig;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class ImBankGatewayConfiguration {
    @Bean
    ImBankGateway imBankGateway(ImBankConfig config, ObjectMapper json, Clock clock,
            ProviderOutboundCallRecorder recorder) {
        return new HttpImBankGateway(config, json, clock, recorder);
    }
}
