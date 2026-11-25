package com.stride.payout.repository;

import com.stride.payout.model.PayoutAccount;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PayoutAccountRepository extends JpaRepository<PayoutAccount, Long> {}
