package com.stride.payout.provider.safke.callback;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * Response returned to Daraja after a ResultURL payload has been stored or identified as a
 * committed duplicate. An application failure prevents this acknowledgement so delivery can retry.
 */
@Getter
@AllArgsConstructor
public class DarajaCallbackAck {
    @JsonProperty("ResultCode")
    private final int resultCode;
    @JsonProperty("ResultDesc")
    private final String resultDesc;
}
