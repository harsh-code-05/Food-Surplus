package com.foodsurplus.offer;

/**
 * Provider contact details revealed to an NGO only after an offer is ACCEPTED.
 */
public record ProviderContactSummary(
        String displayName,
        String email,
        String phone) {
}
