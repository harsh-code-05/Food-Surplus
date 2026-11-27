package com.foodsurplus.security;

import java.nio.charset.StandardCharsets;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

/**
 * Configuration properties for JWT signing and validation.
 */
@ConfigurationProperties(prefix = "app.jwt")
public record JwtProperties(
        String secret,
        long expirationSeconds,
        String issuer) {

    private static final int MIN_SECRET_BYTES = 32;

    public JwtProperties {
        if (!StringUtils.hasText(secret)) {
            throw new IllegalStateException("JWT signing secret (app.jwt.secret / JWT_SECRET) must be configured");
        }
        if (secret.getBytes(StandardCharsets.UTF_8).length < MIN_SECRET_BYTES) {
            throw new IllegalStateException("JWT signing secret must be at least 32 bytes (256 bits) for HS256");
        }
        if (expirationSeconds <= 0) {
            throw new IllegalStateException("JWT expirationSeconds must be positive");
        }
        if (!StringUtils.hasText(issuer)) {
            throw new IllegalStateException("JWT issuer must not be blank");
        }
    }

    @Override
    public String toString() {
        return "JwtProperties[secret=REDACTED, expirationSeconds=" + expirationSeconds + ", issuer=" + issuer + "]";
    }
}
