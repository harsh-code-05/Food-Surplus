package com.foodsurplus.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration properties for verifying Google Identity Services ID tokens.
 */
@ConfigurationProperties(prefix = "app.google")
public record GoogleAuthProperties(String clientId) {

    @Override
    public String toString() {
        return "GoogleAuthProperties[clientIdConfigured=" + (clientId != null && !clientId.isBlank()) + "]";
    }
}
