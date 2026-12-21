package com.stride.payout.provider.safke.callback;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Array of Daraja result parameters. Success requires an amount and a receipt, while a failed
 * result can omit the array entirely and still close the payout as failed.
 */
@Getter
@Setter
@NoArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class DarajaResultParameters {
    @JsonProperty("ResultParameter")
    private List<DarajaResultParameter> parameters;
    @Override
    public String toString() { return "DarajaResultParameters[redacted]"; }
}
