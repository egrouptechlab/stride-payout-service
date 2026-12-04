package com.stride.payout.service;

/** Operator-facing explanation and next step for a payout requiring attention. */
record ManualInterventionGuidance(String happened, String nextStep) {}
