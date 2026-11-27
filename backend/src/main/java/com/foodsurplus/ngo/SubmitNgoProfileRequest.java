package com.foodsurplus.ngo;

import java.time.LocalTime;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import com.foodsurplus.common.EmailNormalizer;
import com.foodsurplus.common.GeoCoordinates;

/**
 * Request body for {@code POST /ngo/profile}. Ownership and initial PENDING status are derived server-side.
 */
public record SubmitNgoProfileRequest(
        @NotBlank @Size(max = 100) String registrationNumber,
        @NotBlank @Size(max = 150) String contactName,
        @NotBlank @Email @Size(max = 254) String contactEmail,
        @NotBlank @Size(max = 30) String contactPhone,
        @NotBlank @Size(max = 500) String address,
        @NotNull Double latitude,
        @NotNull Double longitude,
        @NotNull @Positive Integer memberCount,
        @NotNull @Positive Integer maxServingsPerDonation,
        @NotBlank @Size(max = 100) String acceptedFoodType,
        @NotNull LocalTime dailyPickupStart,
        @NotNull LocalTime dailyPickupEnd) {

    public SubmitNgoProfileRequest {
        registrationNumber = trimOrNull(registrationNumber);
        contactName = trimOrNull(contactName);
        contactEmail = EmailNormalizer.normalize(contactEmail);
        contactPhone = trimOrNull(contactPhone);
        address = trimOrNull(address);
        acceptedFoodType = trimOrNull(acceptedFoodType);
    }

    @AssertTrue(message = "latitude must be between -90 and 90")
    public boolean isLatitudeValid() {
        return GeoCoordinates.isValidLatitude(latitude);
    }

    @AssertTrue(message = "longitude must be between -180 and 180")
    public boolean isLongitudeValid() {
        return GeoCoordinates.isValidLongitude(longitude);
    }

    @AssertTrue(message = "dailyPickupStart must be before dailyPickupEnd")
    public boolean isPickupWindowValid() {
        return dailyPickupStart == null || dailyPickupEnd == null || dailyPickupStart.isBefore(dailyPickupEnd);
    }

    private static String trimOrNull(String value) {
        return value == null ? null : value.trim();
    }
}
