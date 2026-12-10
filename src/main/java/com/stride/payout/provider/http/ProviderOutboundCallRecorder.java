package com.stride.payout.provider.http;

import com.stride.payout.model.ProviderOutboundCall;
import com.stride.payout.repository.ProviderOutboundCallRepository;
import com.stride.shared.util.FailureSummary;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Captures one outbound provider request and its response, raw and unredacted. Never throws: a
 * capture failure must not delay or fail the provider call that triggered it.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ProviderOutboundCallRecorder {
    private final ProviderOutboundCallRepository repository;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(String provider, String operation, Long payoutId, String requestBody,
            Integer responseStatus, String responseBody) {
        try {
            ProviderOutboundCall call = new ProviderOutboundCall();
            call.setProvider(provider);
            call.setOperation(operation);
            call.setPayoutId(payoutId);
            call.setRequestBody(requestBody);
            call.setResponseStatus(responseStatus);
            call.setResponseBody(responseBody);
            repository.saveAndFlush(call);
        } catch (RuntimeException failure) {
            log.warn("[ProviderOutboundCall][NotCaptured] Outbound call could not be stored; proceeding "
                    + "without it. provider={}, operation={}, failure={}",
                    provider, operation, FailureSummary.of(failure));
        }
    }
}
