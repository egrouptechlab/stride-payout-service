package com.stride.payout.provider.safke.callback;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Key and value from ResultParameters. The normalizer reads TransactionAmount and
 * TransactionReceipt; balances, recipient names, and other provider fields are ignored.
 */
@Getter
@Setter
@NoArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class DarajaResultParameter {
    @JsonProperty("Key")
    private String key;
    @JsonProperty("Value")
    private Object value;
    @Override
    public String toString() { return "DarajaResultParameter[redacted]"; }
}
