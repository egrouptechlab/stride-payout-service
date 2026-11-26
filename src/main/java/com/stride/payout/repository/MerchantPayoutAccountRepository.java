package com.stride.payout.repository;

import com.stride.payout.model.MerchantPayoutAccount;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MerchantPayoutAccountRepository extends JpaRepository<MerchantPayoutAccount, Long> {
    Optional<MerchantPayoutAccount> findByMerchantIdAndPayoutAccountId(Long merchantId, Long accountId);
    List<MerchantPayoutAccount> findByMerchantId(Long merchantId);
}
