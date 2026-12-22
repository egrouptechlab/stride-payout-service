package com.stride.payout.repository;

import com.stride.payout.enums.ActiveStatus;
import com.stride.payout.enums.PayoutType;
import com.stride.payout.model.ProviderTariff;

import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/**
 * Stores effective-dated provider tariffs. A row is in effect from its start time up to, but not
 * including, its end time; a null end remains open.
 */
@Repository
public interface ProviderTariffRepository extends JpaRepository<ProviderTariff, Long> {

    @Query("SELECT t FROM ProviderTariff t JOIN PaymentProvider p ON p.id = t.paymentProviderId "
            + "WHERE p.code = :providerCode AND t.payoutType = :type AND t.status = com.stride.payout.enums.ActiveStatus.ACTIVE "
            + "AND t.effectiveFrom <= :at AND (t.effectiveTo IS NULL OR t.effectiveTo > :at)")
    List<ProviderTariff> findEffective(@Param("providerCode") String providerCode,
            @Param("type") PayoutType type,
            @Param("at") LocalDateTime at);

    List<ProviderTariff> findByPaymentProviderIdAndPayoutTypeAndStatus(
            Long paymentProviderId, PayoutType payoutType, ActiveStatus status);
}
