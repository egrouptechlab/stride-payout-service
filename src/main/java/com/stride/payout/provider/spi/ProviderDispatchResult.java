package com.stride.payout.provider.spi;

/**
 * Immediate provider submission outcome. {@link AcceptedPayout} awaits a callback,
 * {@link SettledPayout} is final, {@link RejectedPayout} is a definite failure, and
 * {@link UncertainPayout} may still have reached the provider and must not be resent automatically.
 */
public sealed interface ProviderDispatchResult permits AcceptedPayout, SettledPayout, RejectedPayout, UncertainPayout {}
