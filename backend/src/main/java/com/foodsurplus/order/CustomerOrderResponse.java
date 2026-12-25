package com.foodsurplus.order;

import java.time.Instant;

/**
 * Customer order view returned by reservation, history, and pickup verification endpoints.
 */
public record CustomerOrderResponse(
        Long orderId,
        Long listingId,
        String foodName,
        String restaurantName,
        int servings,
        int totalPriceInr,
        String pickupCode,
        CustomerOrderStatus status,
        String pickupAddress,
        Instant pickupStartAt,
        Instant pickupEndAt,
        Instant cancelUntil,
        Instant createdAt,
        Instant pickedUpAt) {
}
