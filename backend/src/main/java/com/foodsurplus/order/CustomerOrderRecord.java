package com.foodsurplus.order;

import java.time.Instant;

/**
 * Minimal {@code customer_orders} row projection used during locked state transitions.
 */
public record CustomerOrderRecord(
        Long id,
        Long listingId,
        Long customerId,
        int servings,
        int totalPriceInr,
        String pickupCode,
        CustomerOrderStatus status,
        Instant createdAt,
        Instant pickedUpAt) {
}
