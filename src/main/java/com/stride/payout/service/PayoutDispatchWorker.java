package com.stride.payout.service;

import com.stride.payout.config.PayoutDispatchSettings;
import com.stride.payout.model.Bank;
import com.stride.payout.model.Payout;
import com.stride.payout.model.PayoutAccount;
import com.stride.payout.model.PayoutAttempt;
import com.stride.payout.provider.spi.PayoutAttemptState;
import com.stride.payout.provider.spi.PayoutProviderRegistry;
import com.stride.payout.provider.spi.PayoutProviderRequest;
import com.stride.payout.provider.spi.ProviderDisabledException;
import com.stride.payout.repository.BankRepository;
import com.stride.payout.repository.PayoutAccountRepository;
import com.stride.payout.repository.PayoutAttemptRepository;
import com.stride.payout.repository.PayoutRepository;
import com.stride.shared.util.FailureSummary;
import com.stride.shared.util.LogContext;
import jakarta.annotation.PreDestroy;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;

/**
 * Sends API payouts, one virtual thread each, up to a fixed number in flight. A new payout is sent as
 * soon as it is saved; polling picks up retries and anything left behind by a full worker or a
 * restart. The attempt table is the queue and the guarded claim stops a payout being sent twice.
 */
@Component
@Slf4j
public class PayoutDispatchWorker {
    private static final int MAX_SEND_ATTEMPTS = 3;
    private static final List<Duration> SEND_RETRY_GAPS = List.of(Duration.ofSeconds(1), Duration.ofSeconds(3));

    private final PayoutAttemptRepository attempts;
    private final PayoutRepository payouts;
    private final PayoutAccountRepository accounts;
    private final BankRepository banks;
    private final PayoutProviderRegistry providers;
    private final PayoutPersistenceService persistence;
    private final PayoutSender sender;
    private final PayoutDeferralService deferral;
    private final Clock clock;
    private final PayoutDispatchSettings settings;
    private final ExecutorService executor;
    private final Semaphore permits;
    private final AtomicBoolean backlog = new AtomicBoolean();
    private volatile boolean stopping;

    public PayoutDispatchWorker(PayoutAttemptRepository attempts, PayoutRepository payouts,
            PayoutAccountRepository accounts, BankRepository banks, PayoutProviderRegistry providers,
            PayoutPersistenceService persistence, PayoutSender sender, PayoutDeferralService deferral,
            Clock clock, PayoutDispatchSettings settings,
            @Qualifier("payoutDispatchExecutor") ExecutorService executor) {
        this.attempts = attempts;
        this.payouts = payouts;
        this.accounts = accounts;
        this.banks = banks;
        this.providers = providers;
        this.persistence = persistence;
        this.sender = sender;
        this.deferral = deferral;
        this.clock = clock;
        this.settings = settings;
        this.executor = executor;
        this.permits = new Semaphore(settings.getMaxInFlight());
    }

    /**
     * Sends a just-saved payout without waiting for the next poll. Never blocks the caller; when the
     * worker is full the payout stays due and is picked up as soon as a send finishes.
     */
    public void dispatchNow(Long attemptId) {
        if (!stopping && !startSend(attemptId)) backlog.set(true);
    }

    /** Takes no more due payouts than there is room to send. Makes no remote call itself. */
    public void poll() {
        if (stopping) return;
        int free = permits.availablePermits();
        if (free == 0) {
            backlog.set(true);
            return;
        }
        List<Long> due = attempts.findDueIds(PayoutAttemptState.PREPARED, LocalDateTime.now(clock),
                PageRequest.of(0, free));
        if (due.size() == free) backlog.set(true);
        for (Long attemptId : due) {
            if (stopping || !startSend(attemptId)) return;
        }
    }

    private boolean startSend(Long attemptId) {
        if (!permits.tryAcquire()) return false;
        try {
            executor.execute(() -> {
                try {
                    send(attemptId);
                } finally {
                    permits.release();
                }
                // Skipped when send throws, so a failing database is left to the next timed poll.
                if (backlog.compareAndSet(true, false)) poll();
            });
            return true;
        } catch (RejectedExecutionException shuttingDown) {
            permits.release();
            return false;
        }
    }

    void send(Long attemptId) {
        if (stopping || !persistence.claimDue(attemptId)) return;
        try (var ignored = LogContext.payoutIdScope()) {
            submitWithInlineRetry(attemptId);
        }
    }

    private void submitWithInlineRetry(Long attemptId) {
        for (int attempt = 1; attempt <= MAX_SEND_ATTEMPTS; attempt++) {
            try {
                submit(attemptId);
                return;
            } catch (PayoutNotSentException unsent) {
                boolean disabledProvider = unsent.getCause() instanceof ProviderDisabledException;
                if (disabledProvider || attempt == MAX_SEND_ATTEMPTS) {
                    deferNow(attemptId, unsent.getCause());
                    return;
                }
                log.info("[PayoutDispatch][InlineRetry] Not sent yet; retrying within this attempt. attemptId={}, "
                        + "tryCount={}, failure={}", attemptId, attempt, FailureSummary.of(unsent.getCause()));
                sleep(SEND_RETRY_GAPS.get(attempt - 1));
                if (Thread.currentThread().isInterrupted()) {
                    log.info("[PayoutDispatch][InlineRetry] Interrupted mid-retry; failing now instead of risking "
                            + "I/O on an interrupted thread. attemptId={}", attemptId);
                    deferNow(attemptId, unsent.getCause());
                    return;
                }
            } catch (RuntimeException unexpected) {
                // The provider may have been called, so the claim stays for the crash sweep or a callback.
                log.error("[PayoutDispatch][Error] Unexpected failure while sending or recording; the provider may "
                        + "have been called, so the attempt stays CALLING until a callback or the stale-call sweep. "
                        + "attemptId={}, failure={}",
                        attemptId, FailureSummary.of(unexpected));
                return;
            }
        }
    }

    void sleep(Duration duration) {
        try {
            Thread.sleep(duration.toMillis());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /** Clears any interrupt flag for the DB write, then restores it so shutdown still proceeds. */
    private void deferNow(Long attemptId, RuntimeException cause) {
        boolean wasInterrupted = Thread.interrupted();
        try {
            deferral.defer(attemptId, cause);
        } finally {
            if (wasInterrupted) Thread.currentThread().interrupt();
        }
    }

    private void submit(Long attemptId) {
        PayoutAttempt attempt;
        PayoutProviderRequest request;
        PreparedPayout prepared;
        try {
            attempt = attempts.findById(attemptId).orElseThrow();
            Payout payout = payouts.findById(attempt.getPayoutId()).orElseThrow();
            LogContext.putPayoutId(payout.getId());
            PayoutAccount account = accounts.findById(attempt.getSourceAccountId()).orElseThrow();
            request = buildProviderRequest(payout, account);
            prepared = new PreparedPayout(payout.getId(), attemptId, attempt.getProviderCode(),
                    account.getIdentifier(), request.getAmount());
            providers.require(attempt.getProviderCode());
        } catch (RuntimeException unsent) {
            throw new PayoutNotSentException(unsent);
        }
        sender.send(providers.require(prepared.getProviderCode()), prepared, request,
                attempt.getSourceAccountId());
    }

    private PayoutProviderRequest buildProviderRequest(Payout payout, PayoutAccount account) {
        PayoutProviderRequest request = new PayoutProviderRequest();
        request.setPayoutId(payout.getId());
        request.setOriginReference(payout.getMerchantTransactionReference());
        request.setSourceIdentifier(account.getIdentifier());
        request.setRecipientIdentifier(payout.getDestinationAccount());
        request.setRecipientName(payout.getRecipientName());
        request.setAmount(calculateRecipientAmount(payout));
        request.setCurrency(payout.getCurrency());
        request.setPurpose(payout.getPaymentPurpose());
        request.setReference(payout.getDescription());
        request.setDestinationType(payout.getDestinationType());
        request.setAccountReference(payout.getDestinationReference());
        request.setType(payout.getPayoutType());
        if (payout.getBankId() != null) {
            request.setBankCode(banks.findById(payout.getBankId()).map(Bank::getBankCode).orElseThrow());
        }
        return request;
    }

    private BigDecimal calculateRecipientAmount(Payout payout) {
        BigDecimal charges = payout.getCustomerCharges() == null ? BigDecimal.ZERO : payout.getCustomerCharges();
        return payout.getAmount().subtract(charges);
    }

    /** Stops claiming and gives sends already under way time to record their outcome. */
    @PreDestroy
    public void stop() {
        stopping = true;
        executor.shutdown();
        try {
            if (!executor.awaitTermination(settings.getShutdownWait().toMillis(), TimeUnit.MILLISECONDS)) {
                log.error("[PayoutDispatch][Shutdown] Stopping while payouts are still being sent; any left "
                        + "unrecorded will be marked UNKNOWN by the stale-call sweep and need checking with the "
                        + "provider. waitedSeconds={}",
                        settings.getShutdownWait().toSeconds());
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
