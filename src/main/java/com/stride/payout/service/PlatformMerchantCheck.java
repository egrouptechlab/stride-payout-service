package com.stride.payout.service;

import static com.stride.payout.constants.PayoutConstants.SYSTEM_PLATFORM_PAYMENT_SERVICE_CODE;
import static com.stride.payout.constants.PayoutConstants.SYSTEM_REFUND_SERVICE_CODE;
import static com.stride.payout.constants.PayoutConstants.SYSTEM_REVERSAL_SERVICE_CODE;

import com.stride.payout.enums.MerchantServiceStatus;
import com.stride.payout.model.Merchant;
import com.stride.payout.model.MerchantService;
import com.stride.payout.repository.MerchantRepository;
import com.stride.payout.repository.MerchantServiceRepository;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * At startup, checks that the platform merchant (Stride, the merchant flagged {@code is_system}) can
 * take the payouts Finance sends with no merchant headers: it exists, and has an ACTIVE service for
 * each of REVERSAL, REFUND and PLATFORM_PAYMENT. Those services are rows a DBA adds, and a missing
 * one otherwise shows up only when a suspense reversal is refused as "unknown payout service".
 *
 * <p>Runs only while platform merchant creation is switched on. A gap is logged at ERROR, and the
 * service still starts: refusing to start would also stop every other merchant's payouts over a
 * row only the platform merchant needs.</p>
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class PlatformMerchantCheck {
    static final List<String> REQUIRED_SERVICE_CODES = List.of(
            SYSTEM_REVERSAL_SERVICE_CODE, SYSTEM_REFUND_SERVICE_CODE, SYSTEM_PLATFORM_PAYMENT_SERVICE_CODE);

    private final MerchantRepository merchants;
    private final MerchantServiceRepository services;

    @Value("${app.payout.platform-merchant-creation.enabled:${app.payout.merchant-creation.enabled:false}}")
    private boolean platformMerchantCreationEnabled;

    @EventListener(ApplicationReadyEvent.class)
    public void checkPlatformMerchant() {
        if (!platformMerchantCreationEnabled) {
            return;
        }
        Optional<Merchant> platformMerchant = merchants.findBySystemTrue();
        if (platformMerchant.isEmpty()) {
            log.error("[Startup][PlatformMerchant] No merchant is flagged is_system, so every reversal, refund "
                    + "and platform payment will be refused. Flag Stride's merchant row is_system = 1.");
            return;
        }
        Long merchantId = platformMerchant.get().getId();
        List<String> unusable = REQUIRED_SERVICE_CODES.stream()
                .filter(code -> services.findByMerchantIdAndServiceCode(merchantId, code)
                        .map(MerchantService::getStatus)
                        .filter(status -> status == MerchantServiceStatus.ACTIVE)
                        .isEmpty())
                .toList();
        if (!unusable.isEmpty()) {
            log.error("[Startup][PlatformMerchant] The platform merchant has no ACTIVE merchant_service for {}; "
                    + "those payouts will be refused as unknown or inactive services until the rows are added. "
                    + "merchantId={}", unusable, merchantId);
        }
    }
}
