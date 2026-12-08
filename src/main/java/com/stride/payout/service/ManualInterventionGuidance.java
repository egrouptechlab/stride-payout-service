package com.stride.payout.service;

import lombok.Value;

/** Operator-facing explanation and next step for a payout requiring attention. */
@Value
class ManualInterventionGuidance {
    String happened;
    String nextStep;
}
