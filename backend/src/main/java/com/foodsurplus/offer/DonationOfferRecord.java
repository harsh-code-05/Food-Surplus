package com.foodsurplus.offer;

import java.time.Instant;

/**
 * Persisted {@code donation_offers} row returned by matching dispatch.
 */
public record DonationOfferRecord(
        Long id,
        Long listingId,
        Long ngoId,
        OfferStatus status,
        Instant expiresAt,
        String pickupCode) {
}
