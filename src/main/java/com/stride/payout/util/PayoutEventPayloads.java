package com.stride.payout.util;

import com.stride.payout.messaging.publish.FinancePayoutResult;
import com.stride.payout.messaging.publish.NotificationPayoutResult;
import com.stride.payout.model.Payout;
import com.stride.payout.model.PayoutCharge;
import java.math.BigDecimal;
import java.util.List;
import lombok.experimental.UtilityClass;

/**
 * Maps a terminal payout to Finance and Notification event contracts. Customer charges reduce
 * recipient amount, while merchant charges are added to total debit; neither consumer receives
 * the mutable JPA entity itself.
 */
@UtilityClass
public class PayoutEventPayloads {
    public FinancePayoutResult buildFinanceResult(Payout payout, Long organisationId, List<PayoutCharge> charges) {
        FinancePayoutResult event = new FinancePayoutResult();
        event.setPayoutId(payout.getPublicId());
        event.setMerchantId(payout.getMerchantId());
        event.setOrganisationId(organisationId);
        event.setPayoutAccountId(payout.getPayoutAccountId());
        event.setOriginReference(payout.getMerchantTransactionReference());
        event.setAmount(payout.getAmount());
        event.setRecipientAmount(calculateRecipientAmount(payout));
        event.setCustomerCharges(zeroIfNull(payout.getCustomerCharges()));
        event.setMerchantCharges(zeroIfNull(payout.getMerchantCharges()));
        event.setTotalDebit(payout.getAmount().add(zeroIfNull(payout.getMerchantCharges())));
        event.setCurrency(payout.getCurrency());
        event.setStatus(payout.getStatus());
        event.setPayoutType(payout.getPayoutType());
        event.setProviderTransactionId(payout.getProviderTransactionId());
        event.setFailureCode(payout.getResultCode());
        event.setCharges(charges.stream().map(charge -> new FinancePayoutResult.Charge(
                charge.getChargeTypeId(), charge.getAmount(), charge.getPaidBy(),
                charge.getLedgerAccountCode(), charge.getPayeeRef())).toList());
        return event;
    }

    public NotificationPayoutResult buildNotificationResult(Payout payout) {
        NotificationPayoutResult event = new NotificationPayoutResult();
        event.setPayoutId(payout.getPublicId());
        event.setMerchantId(payout.getMerchantId());
        event.setOriginReference(payout.getMerchantTransactionReference());
        event.setRecipientIdentifier(payout.getDestinationAccount());
        event.setReference(payout.getDescription());
        event.setAmount(payout.getAmount());
        event.setRecipientAmount(calculateRecipientAmount(payout));
        event.setCurrency(payout.getCurrency());
        event.setStatus(payout.getStatus());
        event.setProviderTransactionId(payout.getProviderTransactionId());
        return event;
    }

    private BigDecimal calculateRecipientAmount(Payout payout) {
        return payout.getAmount().subtract(zeroIfNull(payout.getCustomerCharges()));
    }

    private BigDecimal zeroIfNull(BigDecimal amount) {
        return amount == null ? BigDecimal.ZERO : amount;
    }
}
