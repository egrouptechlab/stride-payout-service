package com.stride.payout.service;

import com.stride.payout.config.PayoutDispatchSettings;
import com.stride.payout.model.Bank;
import com.stride.payout.model.Payout;
import com.stride.payout.model.PayoutAccount;
import com.stride.payout.model.PayoutAttempt;
import com.stride.payout.provider.spi.PayoutAttemptState;
import com.stride.payout.provider.spi.PayoutProvider;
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
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;

/**
 * Asynchronously dispatches prepared payout attempts. New attempts are scheduled immediately, while
 * periodic scans recover due attempts left by saturation, retries, or a restart. A semaphore bounds
 * concurrent work against the shared database connection pool.
 *
 * <p>Retries are safe only when the failure proves the provider was not contacted. An uncertain
 * provider outcome is left in {@code CALLING} for a callback or the stale-call recovery process;
 * resending it could pay the recipient twice.</p>
 */
@Component
@Slf4j
@RequiredArgsConstructor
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
    @Qualifier("payoutDispatchPermits")
    private final Semaphore permits;
    @Qualifier("payoutDispatchExecutor")
    private final ExecutorService executor;
    /** Set when due work may remain; a completing send drains it as soon as capacity is available. */
    private final AtomicBoolean backlog = new AtomicBoolean();
    private volatile boolean stopping;

    /**
     * Schedules a newly prepared attempt without blocking the caller. If capacity is full, the
     * attempt remains due in storage and the backlog is drained when a send completes.
     */
    public void dispatchNow(Long attemptId) {
        if (stopping) return;
        if (scheduleAttemptDispatch(attemptId)) return;
        backlog.set(true);
    }

    /**
     * Schedules a batch of due attempts, bounded by the permits available at the start of the scan.
     * If the batch fills that limit, marks the backlog so another scan runs when capacity opens.
     */
    public void dispatchDueAttempts() {
        if (stopping) return;
        int free = permits.availablePermits();
        if (free == 0) {
            log.warn("[PayoutDispatch][Saturated] No permits free; no attempts claimed. "
                    + "maxInFlight={}", settings.getMaxInFlight());
            backlog.set(true);
            return;
        }
        List<Long> due = attempts.findDueIds(PayoutAttemptState.PREPARED, LocalDateTime.now(clock),
                PageRequest.of(0, free));
        if (due.size() == free) backlog.set(true);
        int started = 0;
        for (Long attemptId : due) {
            if (stopping) break;
            if (!scheduleAttemptDispatch(attemptId)) break;
            started++;
        }
        log.debug("[PayoutDispatch][DispatchDue] due={}, started={}", due.size(), started);
    }

    /** Returns false when no permit is available or shutdown rejects the task. */
    private boolean scheduleAttemptDispatch(Long attemptId) {
        if (!permits.tryAcquire()) return false;
        try {
            executor.execute(() -> {
                try {
                    claimAndDispatchAttempt(attemptId);
                } finally {
                    permits.release();
                }
                if (backlog.compareAndSet(true, false)) dispatchDueAttempts();
            });
            return true;
        } catch (RejectedExecutionException shuttingDown) {
            permits.release();
            log.info("[PayoutDispatch][ShuttingDown] Dispatch attempted after the executor stopped "
                    + "accepting work; left due for recovery after restart. attemptId={}", attemptId);
            return false;
        }
    }

    /**
     * Claims the attempt with a guarded database update before loading or sending it. A missed
     * claim is normal when another worker or a prior dispatch has already moved the attempt.
     */
    void claimAndDispatchAttempt(Long attemptId) {
        if (stopping) return;
        if (!persistence.claimDue(attemptId)) {
            log.debug("[PayoutDispatch][ClaimMiss] Already claimed, already sent, or no longer "
                    + "PREPARED; nothing to do. attemptId={}", attemptId);
            return;
        }
        try (var ignored = LogContext.openPayoutIdScope()) {
            dispatchWithInlineRetry(attemptId);
        }
    }

    /**
     * Retries only known pre-dispatch failures. Other runtime failures may follow provider contact,
     * so they are not retried or deferred.
     */
    private void dispatchWithInlineRetry(Long attemptId) {
        for (int attempt = 1; true; attempt++) {
            try {
                loadAndSendAttempt(attemptId);
                return;
            } catch (PayoutNotSentException unsent) {
                boolean disabledProvider = unsent.getCause() instanceof ProviderDisabledException;
                if (disabledProvider || attempt == MAX_SEND_ATTEMPTS) {
                    deferAttempt(attemptId, unsent.getCause());
                    return;
                }
                log.info("[PayoutDispatch][InlineRetry] Not sent yet; retrying within this attempt. attemptId={}, "
                        + "tryCount={}, failure={}", attemptId, attempt, FailureSummary.of(unsent.getCause()));
                waitBeforeRetry(SEND_RETRY_GAPS.get(attempt - 1));
                if (Thread.currentThread().isInterrupted()) {
                    log.info("[PayoutDispatch][InlineRetry] Interrupted mid-retry; failing now instead of risking "
                            + "I/O on an interrupted thread. attemptId={}", attemptId);
                    deferAttempt(attemptId, unsent.getCause());
                    return;
                }
            } catch (RuntimeException unexpected) {
                log.error("[PayoutDispatch][Error] Unexpected failure while sending or recording; the provider may "
                        + "have been called, so the attempt stays CALLING until a callback or the stale-call sweep. "
                        + "attemptId={}, failure={}",
                        attemptId, FailureSummary.of(unexpected));
                return;
            }
        }
    }

    /** Preserves interruption so the retry loop can defer instead of starting another send. */
    void waitBeforeRetry(Duration duration) {
        try {
            Thread.sleep(duration.toMillis());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Clears interruption for the deferral database write, then restores it for shutdown handling.
     */
    private void deferAttempt(Long attemptId, RuntimeException cause) {
        boolean wasInterrupted = Thread.interrupted();
        try {
            deferral.defer(attemptId, cause);
        } finally {
            if (wasInterrupted) Thread.currentThread().interrupt();
        }
    }

    /**
     * Keeps failures before {@code sender.send} inside the retry-safe wrapper. That call stays
     * outside the {@code try}: it may contact the provider, so its failures must remain distinguishable
     * from known-unsent failures.
     */
    private void loadAndSendAttempt(Long attemptId) {
        PayoutAttempt attempt;
        PayoutProviderRequest request;
        PreparedPayout prepared;
        PayoutProvider provider;
        try {
            attempt = attempts.findById(attemptId).orElseThrow();
            Payout payout = payouts.findById(attempt.getPayoutId()).orElseThrow();
            LogContext.putPayoutId(payout.getId());
            PayoutAccount account = accounts.findById(attempt.getSourceAccountId()).orElseThrow();
            request = buildProviderRequest(payout, account);
            prepared = new PreparedPayout(payout.getId(), attemptId, attempt.getProviderCode(),
                    account.getIdentifier(), request.getAmount());
            provider = providers.require(attempt.getProviderCode());
        } catch (RuntimeException unsent) {
            throw new PayoutNotSentException(unsent);
        }
        sender.send(provider, prepared, request, attempt.getSourceAccountId());
    }

    /** Maps a persisted payout and source account into the provider request shape. */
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

    /** The provider receives the payout amount net of any charge paid by the customer. */
    private BigDecimal calculateRecipientAmount(Payout payout) {
        BigDecimal charges = payout.getCustomerCharges() == null ? BigDecimal.ZERO : payout.getCustomerCharges();
        return payout.getAmount().subtract(charges);
    }

    /**
     * Stops accepting new work and waits for active sends. A timeout does not cancel in-flight
     * provider calls; their outcomes remain subject to callback or stale-call recovery.
     */
    @PreDestroy
    public void shutdown() {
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
