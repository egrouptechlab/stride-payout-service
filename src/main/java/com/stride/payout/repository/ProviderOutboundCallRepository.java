package com.stride.payout.repository;

import com.stride.payout.model.ProviderOutboundCall;
import org.springframework.data.jpa.repository.JpaRepository;

/** Write-only from the application's side: every row is captured once, never read back here. */
public interface ProviderOutboundCallRepository extends JpaRepository<ProviderOutboundCall, Long> {
}
