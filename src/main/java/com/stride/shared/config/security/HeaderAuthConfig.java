package com.stride.shared.config.security;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Header-trust enforcement under {@code app.auth.headers}.
 *
 * <p>{@code requireGrants} is a local-testing escape hatch only - it must stay {@code true}
 * everywhere else, since it controls whether a caller can skip providing any grants at all
 * (organisationId/roleGrants), which most authorization decisions depend on.</p>
 *
 * <p>{@code requireSignedGrants} is a security hardening switch: once {@code true}, a plain,
 * unsigned X-User-Grants header is never trusted for claims - only a verified
 * X-User-Grants-Signed counts. Defaults {@code false} because identity-service does not actually
 * sign grants yet ({@link SignedGrantsVerifier} is scaffolding); turn this on once that contract
 * is live, not before - every caller still sending the plain header would otherwise be rejected.</p>
 */
@Getter
@Setter
@Configuration
@ConfigurationProperties(prefix = "app.auth.headers")
public class HeaderAuthConfig {
    private boolean requireGrants = true;
    private boolean requireSignedGrants = false;
}
