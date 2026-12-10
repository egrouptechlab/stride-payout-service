/**
 * The extension point for adding a payment provider or payout method. Nothing in
 * {@link com.stride.payout.service} branches on a provider code: it always goes through
 * {@link com.stride.payout.provider.spi.PayoutProviderRegistry} or
 * {@link com.stride.payout.provider.spi.PayoutMethodRegistry} instead. To add a new provider
 * (see {@code com.stride.payout.provider.imbank} or {@code com.stride.payout.provider.safke} for
 * worked examples), implement the two interfaces below as {@code @Component}s; nothing in this
 * package or in {@code com.stride.payout.service} needs to change.
 *
 * <ul>
 *   <li>{@link com.stride.payout.provider.spi.PayoutProvider} — one implementation per provider
 *       code; submits a prepared payout and reports settlement, queueing, rejection, or
 *       uncertainty. {@link com.stride.payout.provider.spi.PayoutProviderRegistry} resolves it by
 *       {@link com.stride.payout.provider.spi.PayoutProvider#providerCode()}.</li>
 *   <li>{@link com.stride.payout.provider.spi.PayoutMethodHandler} — one implementation per
 *       provider/method-name combination; validates the request and normalizes its destination
 *       before a payout is ever persisted. {@link com.stride.payout.provider.spi.PayoutMethodRegistry}
 *       resolves it by provider code and method name together.</li>
 * </ul>
 *
 * <p>The immediate outcome of a {@code dispatch} call is one of
 * {@link com.stride.payout.provider.spi.AcceptedPayout},
 * {@link com.stride.payout.provider.spi.SettledPayout},
 * {@link com.stride.payout.provider.spi.RejectedPayout}, or
 * {@link com.stride.payout.provider.spi.UncertainPayout} — see
 * {@link com.stride.payout.provider.spi.ProviderDispatchResult} for which is safe to retry.
 * {@link com.stride.payout.provider.spi.PreDispatchException},
 * {@link com.stride.payout.provider.spi.ProviderValidationException}, and
 * {@link com.stride.payout.provider.spi.ProviderDisabledException} are the three failures a
 * provider or method handler may throw instead of returning a result; anything else thrown is
 * treated as an uncertain outcome, never a safe-to-retry one.</p>
 */
package com.stride.payout.provider.spi;
