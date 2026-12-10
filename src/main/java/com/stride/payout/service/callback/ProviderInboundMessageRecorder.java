package com.stride.payout.service.callback;

import com.stride.payout.model.ProviderInboundMessage;
import com.stride.payout.repository.ProviderInboundMessageRepository;
import com.stride.shared.util.FailureSummary;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Captures an inbound provider callback body before anything attempts to parse it, and links it
 * to a payout later if one is resolved. Neither method ever throws: a capture failure must not
 * stop the callback that triggered it from being acknowledged.
 *
 * <p>The repository call runs through a {@link TransactionTemplate} rather than a declarative
 * {@code @Transactional} method, and the try/catch wraps the whole {@code execute} call rather
 * than sitting inside it. A repository failure caught <em>inside</em> a {@code @Transactional}
 * method still leaves that method's own transaction marked rollback-only; returning normally from
 * a swallowed catch then makes the surrounding proxy's commit throw {@code
 * UnexpectedRollbackException} anyway. {@code TransactionTemplate.execute} rolls back immediately
 * and rethrows the original failure when its callback throws, so catching outside it is the only
 * way to truly swallow the failure.
 */
@Service
@Slf4j
public class ProviderInboundMessageRecorder {
    private final ProviderInboundMessageRepository repository;
    private final TransactionTemplate requiresNew;

    public ProviderInboundMessageRecorder(ProviderInboundMessageRepository repository,
            PlatformTransactionManager transactionManager) {
        this.repository = repository;
        this.requiresNew = new TransactionTemplate(transactionManager);
        this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public Long recordUnconditionally(String provider, String operation, String rawBody) {
        try {
            return requiresNew.execute(status -> {
                ProviderInboundMessage message = new ProviderInboundMessage();
                message.setProvider(provider);
                message.setOperation(operation);
                message.setRawBody(rawBody);
                return repository.saveAndFlush(message).getId();
            });
        } catch (RuntimeException failure) {
            log.warn("[ProviderInboundMessage][NotCaptured] Inbound callback could not be stored; "
                    + "proceeding without it. provider={}, operation={}, failure={}",
                    provider, operation, FailureSummary.of(failure));
            return null;
        }
    }

    public void linkToPayout(Long inboundMessageId, Long payoutId) {
        if (inboundMessageId == null) return;
        try {
            requiresNew.executeWithoutResult(status -> repository.updatePayoutId(inboundMessageId, payoutId));
        } catch (RuntimeException failure) {
            log.warn("[ProviderInboundMessage][NotLinked] Could not link the captured callback to its payout. "
                    + "inboundMessageId={}, payoutId={}, failure={}",
                    inboundMessageId, payoutId, FailureSummary.of(failure));
        }
    }
}
