package com.stride.platform.dto;

import lombok.Value;

/** How many failed payouts carry one result code ({@code null} when none was recorded). */
@Value
public class PayoutFailureCodeRow {
    String resultCode;
    Long count;
}
