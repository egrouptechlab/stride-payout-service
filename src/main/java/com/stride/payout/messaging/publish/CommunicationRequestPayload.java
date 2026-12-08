package com.stride.payout.messaging.publish;

import com.stride.payout.enums.NotificationType;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.Value;

/** Shared communication queue contract; the recipient is sent only to communication, never logged. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CommunicationRequestPayload {
    private String senderName;
    private String referenceNumber;
    private List<NotificationEnvelope> envelope;

    /** A rendered notification; recipients and message content must not appear in logs. */
    @Value
    @AllArgsConstructor
    public static class NotificationEnvelope {
        String mobileNumber;
        String email;
        String message;
        NotificationType notificationType;

        @Override
        public String toString() {
            return "NotificationEnvelope(notificationType=" + notificationType + ")";
        }
    }
}
