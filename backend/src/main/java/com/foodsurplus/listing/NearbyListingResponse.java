package com.foodsurplus.listing;

import java.time.Instant;

/**
 * Customer discovery view returned by {@code GET /listings/nearby} for active SELL listings.
 */
public record NearbyListingResponse(
        Long listingId,
        String restaurantName,
        String foodName,
        Integer originalPriceInr,
        Instant preparedAt,
        String photoData,
        Instant safeTill,
        FoodType foodType,
        int discountedPriceInr,
        int remainingServings,
        double distanceKm,
        Instant pickupStartAt,
        Instant pickupEndAt,
        Instant sellUntil) {
}
