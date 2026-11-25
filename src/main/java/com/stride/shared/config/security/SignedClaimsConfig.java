package com.stride.shared.config.security;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Binds the public key used to verify signed authorization grants.
 * The setting is optional so local environments can run without signed grants.
 */
@Configuration
@Getter
@Setter
@ConfigurationProperties(prefix = "app.auth.signed-claims")
public class SignedClaimsConfig {

    /**
     * PEM-encoded RSA public key used by the signed-grants verifier.
     * A blank value leaves signed-grant verification disabled.
     */
    private String publicKey = "";
}
