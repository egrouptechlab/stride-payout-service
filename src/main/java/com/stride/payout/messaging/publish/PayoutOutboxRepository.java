package com.stride.payout.messaging.publish;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PayoutOutboxRepository extends JpaRepository<PayoutOutboxEvent, Long> {
    List<PayoutOutboxEvent> findTop100ByPublishedAtIsNullOrderByIdAsc();
}
