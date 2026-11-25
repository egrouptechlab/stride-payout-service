package com.stride.shared.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Identity claims assembled from proxy headers by
 * {@link com.stride.shared.config.security.HeaderAuthFilter}. Member ID and scoped role grants
 * come from the grants JSON, not standalone headers.
 *
 * <p>{@code organisationId} supports merchant resolution but is pending an identity-service
 * contract change. Merchant API calls require identity to supply it.</p>
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class TokenClaims {
    private Integer userId;
    /**
     * The linked member ID; {@code null} for staff/non-group users.
     */
    private Integer memberId;
    /**
     * Placeholder — see the class Javadoc. Always {@code null} until identity's contract adds it.
     */
    private Long organisationId;
    private List<String> roles;
    /**
     * One entry per active role assignment, preserving which group/account each applies to.
     */
    private List<RoleGrant> roleGrants;
}
