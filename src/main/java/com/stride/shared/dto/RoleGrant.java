package com.stride.shared.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * A single scoped role assignment, mirroring identity-service's {@code RoleGrant} shape as carried
 * in the {@code X-User-Grants} header of {@code /auth/validate}'s response. {@code scope} is kept
 * as a raw string (rather than importing identity-service's enum) so this DTO stays tolerant of
 * that service evolving its scope values independently.
 *
 * {@code role} identifies the role; {@code scope} is {@code GLOBAL} or {@code GROUP}.
 * {@code groupId} and {@code accountId} identify the assignment's scope and may be {@code null}.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public final class RoleGrant {
    private String role;
    private String scope;
    private Integer groupId;
    private Integer accountId;
}
