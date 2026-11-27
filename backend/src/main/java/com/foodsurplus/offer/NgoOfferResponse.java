package com.foodsurplus.offer;

import java.time.Instant;

import com.foodsurplus.listing.FoodType;

/**
 * Offer summary returned by NGO offer endpoints. Exact {@code pickupAddress}, agreed pickup
 * window, {@code providerContact}, and {@code pickupCode} are masked as {@code null} unless
 * {@code status == ACCEPTED || status == COLLECTED}.
 */
public record NgoOfferResponse(
        Long offerId,
        Long listingId,
        OfferStatus status,
        Instant expiresAt,
        double distanceKm,
        String foodName,
        FoodType foodType,
        int servings,
        Instant pickupStartAt,
        Instant pickupEndAt,
        Instant safeTill,
        String pickupAddress,
        Instant agreedPickupStartAt,
        Instant agreedPickupEndAt,
        ProviderContactSummary providerContact,
        String pickupCode,
        Instant collectedAt) {
}
