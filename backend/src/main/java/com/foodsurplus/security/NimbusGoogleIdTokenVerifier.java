package com.foodsurplus.security;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Set;

import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import com.foodsurplus.auth.GoogleIdTokenVerifier;
import com.foodsurplus.auth.GoogleUserClaims;
import com.foodsurplus.common.ApiException;

/**
 * Verifies Google Identity Services ID tokens against Google's JWK set and validates issuer,
 * audience, expiry, and verified-email claims.
 */
@Component
public class NimbusGoogleIdTokenVerifier implements GoogleIdTokenVerifier {

    private static final String GOOGLE_JWKS_URI = "https://www.googleapis.com/oauth2/v3/certs";
    private static final Set<String> VALID_ISSUERS = Set.of("https://accounts.google.com", "accounts.google.com");
    private static final long CLOCK_SKEW_SECONDS = 60L;

    private final GoogleAuthProperties properties;
    private final Clock clock;
    private volatile JwtDecoder cachedDecoder;
    private volatile String configuredClientId;

    public NimbusGoogleIdTokenVerifier(GoogleAuthProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    public GoogleUserClaims verify(String idToken) {
        String expectedClientId = properties.clientId();
        if (!StringUtils.hasText(expectedClientId)) {
            throw ApiException.serviceUnavailable("Google Sign-In is not configured on the server");
        }
        if (!StringUtils.hasText(idToken)) {
            throw ApiException.unauthorized("Invalid Google token");
        }

        Jwt jwt;
        try {
            jwt = getOrCreateDecoder(expectedClientId.trim()).decode(idToken.trim());
        } catch (JwtException | IllegalArgumentException ex) {
            throw ApiException.unauthorized("Invalid Google token");
        }

        String sub = jwt.getSubject();
        String email = jwt.getClaimAsString("email");
        Object emailVerifiedClaim = jwt.getClaim("email_verified");
        boolean emailVerified = Boolean.TRUE.equals(emailVerifiedClaim);
        String displayName = jwt.getClaimAsString("name");

        if (!StringUtils.hasText(sub) || !StringUtils.hasText(email) || !emailVerified) {
            throw ApiException.unauthorized("Invalid Google token");
        }

        return new GoogleUserClaims(sub.trim(), email.trim(), true, displayName);
    }

    private JwtDecoder getOrCreateDecoder(String expectedClientId) {
        if (cachedDecoder != null && expectedClientId.equals(configuredClientId)) {
            return cachedDecoder;
        }
        synchronized (this) {
            if (cachedDecoder == null || !expectedClientId.equals(configuredClientId)) {
                NimbusJwtDecoder nimbus = NimbusJwtDecoder.withJwkSetUri(GOOGLE_JWKS_URI).build();
                nimbus.setJwtValidator(buildValidator(expectedClientId));
                cachedDecoder = nimbus;
                configuredClientId = expectedClientId;
            }
            return cachedDecoder;
        }
    }

    private OAuth2TokenValidator<Jwt> buildValidator(String expectedClientId) {
        return jwt -> {
            Instant now = clock.instant();
            Instant expiresAt = jwt.getExpiresAt();
            if (expiresAt == null || now.minusSeconds(CLOCK_SKEW_SECONDS).isAfter(expiresAt)) {
                return OAuth2TokenValidatorResult.failure(
                        new OAuth2Error("invalid_token", "Google ID token is expired", null));
            }

            Instant notBefore = jwt.getNotBefore();
            if (notBefore != null && now.plusSeconds(CLOCK_SKEW_SECONDS).isBefore(notBefore)) {
                return OAuth2TokenValidatorResult.failure(
                        new OAuth2Error("invalid_token", "Google ID token is not yet active", null));
            }

            String issuer = jwt.getClaimAsString("iss");
            if (!StringUtils.hasText(issuer) || !VALID_ISSUERS.contains(issuer)) {
                return OAuth2TokenValidatorResult.failure(
                        new OAuth2Error("invalid_token", "Invalid Google token issuer", null));
            }

            List<String> audience = jwt.getAudience();
            if (audience == null || !audience.contains(expectedClientId)) {
                return OAuth2TokenValidatorResult.failure(
                        new OAuth2Error("invalid_token", "Google token audience mismatch", null));
            }

            return OAuth2TokenValidatorResult.success();
        };
    }
}
