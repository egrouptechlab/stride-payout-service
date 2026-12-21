package com.stride.payout.provider.safke.callback;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Outer ResultURL payload sent by Daraja after B2C processing. Only the nested Result is mapped;
 * provider metadata outside settlement fields does not influence payout state.
 */
@Getter
@Setter
@NoArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class DarajaB2cCallback {
    @JsonProperty("Result")
    private DarajaResult result;
    @Override
    public String toString() { return "DarajaB2cCallback[redacted]"; }
}
