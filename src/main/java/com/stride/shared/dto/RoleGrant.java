package com.stride.shared.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Identity's signed role assignment: GLOBAL has no organisation ID; MERCHANT has one.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public final class RoleGrant {
    private String role;
    private String scope;
    private Long organisationId;
}
