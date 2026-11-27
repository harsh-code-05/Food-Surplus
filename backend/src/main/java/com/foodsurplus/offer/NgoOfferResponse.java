package com.foodsurplus.offer;

import java.time.Instant;

import com.foodsurplus.listing.FoodType;

/**
 * Offer summary returned by NGO offer endpoints. Exact {@code pickupAddress}, agreed pickup
 * window, and {@code providerContact} are masked as {@code null} unless {@code status == ACCEPTED}.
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
        ProviderContactSummary providerContact) {
}
