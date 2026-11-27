package com.foodsurplus.matching;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configurable matching radius, offer expiration, and SELL-to-DONATE fallback settings.
 */
@ConfigurationProperties(prefix = "app.matching")
public record MatchingProperties(
        double defaultRadiusKm,
        long offerTtlMinutes,
        long minDonateFallbackMinutes) {

    public MatchingProperties {
        if (!Double.isFinite(defaultRadiusKm) || defaultRadiusKm <= 0) {
            throw new IllegalStateException("app.matching.default-radius-km must be positive");
        }
        if (offerTtlMinutes <= 0) {
            throw new IllegalStateException("app.matching.offer-ttl-minutes must be positive");
        }
        if (minDonateFallbackMinutes <= 0) {
            throw new IllegalStateException("app.matching.min-donate-fallback-minutes must be positive");
        }
    }
}
