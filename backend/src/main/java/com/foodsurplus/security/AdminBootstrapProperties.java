package com.foodsurplus.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Opt-in environment configuration for creating a local ADMIN account at startup.
 */
@ConfigurationProperties(prefix = "app.admin-bootstrap")
public record AdminBootstrapProperties(
        boolean enabled,
        String email,
        String password,
        String displayName,
        String phone) {

    @Override
    public String toString() {
        return "AdminBootstrapProperties[enabled=" + enabled + ", email=" + email + ", password=REDACTED]";
    }
}
