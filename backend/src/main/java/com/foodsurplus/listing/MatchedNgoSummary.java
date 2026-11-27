package com.foodsurplus.listing;

import java.time.Instant;

import com.foodsurplus.offer.OfferStatus;

/**
 * Handoff details of the NGO whose offer was ACCEPTED or COLLECTED for a listing.
 * Never includes {@code pickupCode} so providers must verify it with the NGO at counter pickup.
 */
public record MatchedNgoSummary(
        Long ngoId,
        String organizationName,
        String contactName,
        String contactEmail,
        String contactPhone,
        OfferStatus offerStatus,
        Instant agreedPickupStartAt,
        Instant agreedPickupEndAt,
        Instant collectedAt) {
}
