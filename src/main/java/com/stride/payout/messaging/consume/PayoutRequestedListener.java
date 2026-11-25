package com.stride.payout.messaging.consume;

import com.stride.payout.service.PayoutDispatchService;
import lombok.RequiredArgsConstructor;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/**
 * Consumes approved payout requests from Collection. Redelivery enters the same merchant origin
 * reference check and guarded attempt claim used by the merchant API. A claimed attempt is not
 * resubmitted unless an error known to occur before provider contact explicitly releases it.
 */
@Component
@RequiredArgsConstructor
public class PayoutRequestedListener {
    private final PayoutDispatchService dispatch;

    @RabbitListener(queues = "#{@rabbitQueueConfig.exchanges['collection'].queues['payouts'].name}",
            containerFactory = "payoutRabbitListenerContainerFactory")
    public void onRequested(PayoutRequestedEvent event) {
        event.setChannel("SYSTEM");
        dispatch.handle(event);
    }
}
