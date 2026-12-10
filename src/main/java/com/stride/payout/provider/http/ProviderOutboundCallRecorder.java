package com.stride.payout.provider.http;

import com.stride.payout.model.ProviderOutboundCall;
import com.stride.payout.repository.ProviderOutboundCallRepository;
import com.stride.shared.util.FailureSummary;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Captures one outbound provider request and its response, raw and unredacted. Never throws: a
 * capture failure must not delay or fail the provider call that triggered it.
 *
 * <p>Runs through a {@link TransactionTemplate} rather than a declarative {@code @Transactional}
 * method, with the try/catch wrapping the whole {@code execute} call. Catching a repository
 * failure <em>inside</em> a {@code @Transactional} method still leaves that method's own
 * transaction marked rollback-only, so returning normally afterward makes the surrounding proxy's
 * commit throw {@code UnexpectedRollbackException} anyway — see {@code
 * ProviderInboundMessageRecorder} for the same reasoning.
 */
@Service
@Slf4j
public class ProviderOutboundCallRecorder {
    private final ProviderOutboundCallRepository repository;
    private final TransactionTemplate requiresNew;

    public ProviderOutboundCallRecorder(ProviderOutboundCallRepository repository,
            PlatformTransactionManager transactionManager) {
        this.repository = repository;
        this.requiresNew = new TransactionTemplate(transactionManager);
        this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public void record(String provider, String operation, Long payoutId, String requestBody,
            Integer responseStatus, String responseBody) {
        try {
            requiresNew.executeWithoutResult(status -> {
                ProviderOutboundCall call = new ProviderOutboundCall();
                call.setProvider(provider);
                call.setOperation(operation);
                call.setPayoutId(payoutId);
                call.setRequestBody(requestBody);
                call.setResponseStatus(responseStatus);
                call.setResponseBody(responseBody);
                repository.saveAndFlush(call);
            });
        } catch (RuntimeException failure) {
            log.warn("[ProviderOutboundCall][NotCaptured] Outbound call could not be stored; proceeding "
                    + "without it. provider={}, operation={}, failure={}",
                    provider, operation, FailureSummary.of(failure));
        }
    }
}
