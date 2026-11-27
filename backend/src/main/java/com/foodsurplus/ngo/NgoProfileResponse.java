package com.foodsurplus.ngo;

import java.time.Instant;
import java.time.LocalTime;

/**
 * NGO profile representation returned by NGO self-service and admin review endpoints.
 */
public record NgoProfileResponse(
        Long userId,
        String registrationNumber,
        String contactName,
        String contactEmail,
        String contactPhone,
        String address,
        double latitude,
        double longitude,
        int memberCount,
        int maxServingsPerDonation,
        String acceptedFoodType,
        LocalTime dailyPickupStart,
        LocalTime dailyPickupEnd,
        VerificationStatus verificationStatus,
        Long reviewedBy,
        Instant reviewedAt) {
}
