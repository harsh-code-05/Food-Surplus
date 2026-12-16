package com.foodsurplus.listing;

import java.time.Instant;

/**
 * Surplus food listing representation returned by provider listing endpoints.
 * {@code matchedNgo} is populated only when an offer on this listing has been ACCEPTED.
 */
public record ListingResponse(
        Long id,
        Long providerId,
        String foodName,
        int servings,
        Integer originalPriceInr,
        Instant preparedAt,
        String photoData,
        boolean autoDonate,
        FoodType foodType,
        String pickupAddress,
        double pickupLatitude,
        double pickupLongitude,
        Instant pickupStartAt,
        Instant pickupEndAt,
        Instant safeTill,
        ListingMode mode,
        ListingStatus status,
        Instant createdAt,
        Integer discountedPriceInr,
        Integer remainingServings,
        Instant sellUntil,
        boolean hasReservedOrders,
        MatchedNgoSummary matchedNgo) {
}
