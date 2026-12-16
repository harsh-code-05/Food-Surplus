package com.foodsurplus.ngo;

import java.time.LocalTime;

/**
 * Projection of an {@code APPROVED} NGO profile evaluated during listing matching.
 */
public record NgoMatchCandidate(
        Long userId,
        String organizationName,
        double latitude,
        double longitude,
        int maxServingsPerDonation,
        String acceptedFoodType,
        LocalTime dailyPickupStart,
        LocalTime dailyPickupEnd) {
}
