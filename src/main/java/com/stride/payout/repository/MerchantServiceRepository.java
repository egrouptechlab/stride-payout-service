package com.stride.payout.repository;

import com.stride.payout.model.MerchantService;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MerchantServiceRepository extends JpaRepository<MerchantService, Long> {
    Optional<MerchantService> findByMerchantIdAndServiceCode(Long merchantId, String serviceCode);

    Optional<MerchantService> findByIdAndMerchantId(Long id, Long merchantId);

    List<MerchantService> findByMerchantIdOrderByServiceCodeAsc(Long merchantId);
}
