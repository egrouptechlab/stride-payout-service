package com.stride.platform.dto;

/** How many failed payouts carry one result code ({@code null} when none was recorded). */
public record PayoutFailureCodeRow(String resultCode, Long count) {
}
