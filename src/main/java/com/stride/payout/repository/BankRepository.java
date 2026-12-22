package com.stride.payout.repository;

import com.stride.payout.enums.BankStatus;
import com.stride.payout.model.Bank;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BankRepository extends JpaRepository<Bank, Long> {
    Optional<Bank> findFirstByBankCodeAndStatusOrderByIdAsc(String bankCode, BankStatus status);
}
