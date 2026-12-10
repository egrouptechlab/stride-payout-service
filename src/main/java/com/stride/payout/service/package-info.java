/**
 * Orchestrates one payout from merchant request to provider dispatch. A request flows through
 * {@link com.stride.payout.service.PayoutRequestService} (translate the API call), then
 * {@link com.stride.payout.service.PayoutDispatchService} (validate, route, price, create or
 * replay), then {@link com.stride.payout.service.PayoutDispatchWorker} (send it, off the caller's
 * thread). Provider-specific behavior never lives here: see
 * {@link com.stride.payout.provider.spi} for that extension seam.
 *
 * <p>Classes a newcomer is most likely to need, by the question being asked:</p>
 * <ul>
 *   <li><b>"A merchant is calling the API"</b> —
 *       {@link com.stride.payout.service.PayoutRequestService} (create/replay a payout),
 *       {@link com.stride.payout.service.PayoutLookupService} (read-only lookups),
 *       {@link com.stride.payout.service.PayoutRequestValidator} (request-shape rules).</li>
 *   <li><b>"How is a request routed, priced, and turned into a saved payout"</b> —
 *       {@link com.stride.payout.service.PayoutDispatchService} (the sequencer),
 *       {@link com.stride.payout.service.PayoutEligibilityResolver} (which source/provider),
 *       {@link com.stride.payout.service.PayoutPricingResolver} (system + provider charges),
 *       {@link com.stride.payout.service.PayoutChargeResolver} and
 *       {@link com.stride.payout.service.ProviderTariffResolver} (the two fee inputs it combines),
 *       {@link com.stride.payout.service.PayoutPersistenceService} (what actually gets saved).</li>
 *   <li><b>"How does a prepared payout actually reach the provider"</b> —
 *       {@link com.stride.payout.service.PayoutDispatchWorker} (schedules, bounds concurrency),
 *       {@link com.stride.payout.service.PayoutSender} (one claimed attempt, one send),
 *       {@link com.stride.payout.service.PayoutDeferralService} (what to do when a send provably
 *       never reached the provider).</li>
 *   <li><b>"Something didn't finish; who notices"</b> —
 *       {@link com.stride.payout.service.PayoutRecoveryService} (crash/restart leftovers),
 *       {@link com.stride.payout.service.ManualIntervention} (the operator-facing alert line).</li>
 *   <li><b>"Identity sync, not a payout at all"</b> —
 *       {@link com.stride.payout.service.MerchantSyncService}.</li>
 * </ul>
 *
 * <p>The rest ({@code PayoutContext}, {@code PayoutCreationCommand}, {@code PayoutDispatchPlan},
 * {@code PayoutReplay}, {@code PreparedPayout}, {@code PreparedPayoutRequest},
 * {@code PricedPayoutRequest}, {@code ManualInterventionGuidance}) are small, package-private
 * value carriers passed between the classes above, not independent responsibilities — read the
 * class whose method returns or accepts one, not the carrier itself, to learn what it means.</p>
 */
package com.stride.payout.service;
