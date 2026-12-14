package com.stride.shared.config.security;

import com.stride.shared.dto.TokenClaims;
import com.stride.shared.util.JsonUtils;

import jakarta.annotation.PostConstruct;
import java.security.KeyFactory;
import java.security.NoSuchAlgorithmException;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;

/**
 * Verifies {@code X-User-Grants-Signed} using a configured RSA public key, token timestamps
 * and the expected audience. Signed headers are rejected when no key is configured.
 *
 * <p>This is scaffolding pending identity-service's signing contract; no JWKS endpoint is
 * integrated. It verifies grants only, not the separate proxy user-ID and roles headers.</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SignedGrantsVerifier {

    /**
     * Provisional audience; confirm with identity-service before enabling signed grants.
     */
    static final String EXPECTED_AUDIENCE = "psp.collection";

    private final SignedClaimsConfig properties;

    private JwtDecoder decoder;

    @PostConstruct
    void init() {
        String publicKeyPem = properties.getPublicKey();
        decoder = publicKeyPem == null || publicKeyPem.isBlank() ? null : buildDecoder(publicKeyPem);
    }

    public boolean isConfigured() {
        return decoder != null;
    }

    public Optional<TokenClaims> verify(String signedGrants) {
        if (decoder == null) {
            log.error("[AUTH][SignedClaims] Signed grants received but app.auth.signed-claims.public-key is not "
                    + "set, so the request is refused.");
            return Optional.empty();
        }

        try {
            Jwt jwt = decoder.decode(signedGrants);
            return JsonUtils.convertValue(jwt.getClaims(), TokenClaims.class);
        } catch (JwtException e) {
            log.error("[AUTH][SignedClaims] Signed grants failed verification (signature, expiry or audience), so "
                    + "the request is refused.",
                    e);
            return Optional.empty();
        }
    }

    private static JwtDecoder buildDecoder(String publicKeyPem) {
        NimbusJwtDecoder nimbusDecoder = NimbusJwtDecoder.withPublicKey(parsePublicKey(publicKeyPem)).build();
        OAuth2TokenValidator<Jwt> validator = JwtValidators.createDefaultWithValidators(
                new JwtClaimValidator<List<String>>("aud",
                        audiences -> audiences != null && audiences.contains(EXPECTED_AUDIENCE)));
        nimbusDecoder.setJwtValidator(validator);
        return nimbusDecoder;
    }

    private static RSAPublicKey parsePublicKey(String pem) {
        try {
            String base64 = pem
                    .replace("-----BEGIN PUBLIC KEY-----", "")
                    .replace("-----END PUBLIC KEY-----", "")
                    .replace("\\n", "")
                    .replaceAll("\\s", "");
            byte[] decoded = Base64.getDecoder().decode(base64);
            return (RSAPublicKey) KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(decoded));
        } catch (NoSuchAlgorithmException | InvalidKeySpecException | IllegalArgumentException e) {
            throw new IllegalStateException("app.auth.signed-claims.public-key is not a valid RSA public key", e);
        }
    }
}
