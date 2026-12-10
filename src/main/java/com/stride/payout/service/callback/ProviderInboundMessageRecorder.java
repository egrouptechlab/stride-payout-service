package com.stride.payout.service.callback;

import com.stride.payout.model.ProviderInboundMessage;
import com.stride.payout.repository.ProviderInboundMessageRepository;
import com.stride.shared.util.FailureSummary;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Captures an inbound provider callback body before anything attempts to parse it, and links it
 * to a payout later if one is resolved. Neither method ever throws: a capture failure must not
 * stop the callback that triggered it from being acknowledged.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ProviderInboundMessageRecorder {
    private final ProviderInboundMessageRepository repository;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Long recordUnconditionally(String provider, String operation, String rawBody) {
        try {
            ProviderInboundMessage message = new ProviderInboundMessage();
            message.setProvider(provider);
            message.setOperation(operation);
            message.setRawBody(rawBody);
            return repository.saveAndFlush(message).getId();
        } catch (RuntimeException failure) {
            log.warn("[ProviderInboundMessage][NotCaptured] Inbound callback could not be stored; "
                    + "proceeding without it. provider={}, operation={}, failure={}",
                    provider, operation, FailureSummary.of(failure));
            return null;
        }
    }

    @Transactional
    public void linkToPayout(Long inboundMessageId, Long payoutId) {
        if (inboundMessageId == null) return;
        try {
            repository.updatePayoutId(inboundMessageId, payoutId);
        } catch (RuntimeException failure) {
            log.warn("[ProviderInboundMessage][NotLinked] Could not link the captured callback to its payout. "
                    + "inboundMessageId={}, payoutId={}, failure={}",
                    inboundMessageId, payoutId, FailureSummary.of(failure));
        }
    }
}
