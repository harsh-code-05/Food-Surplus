package com.foodsurplus.listing;

import java.time.Instant;

import com.foodsurplus.offer.OfferStatus;

/**
 * Handoff details of the NGO whose offer was ACCEPTED for a listing.
 */
public record MatchedNgoSummary(
        Long ngoId,
        String organizationName,
        String contactName,
        String contactEmail,
        String contactPhone,
        OfferStatus offerStatus,
        Instant agreedPickupStartAt,
        Instant agreedPickupEndAt) {
}
