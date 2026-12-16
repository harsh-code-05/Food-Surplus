package com.foodsurplus.listing;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import com.foodsurplus.common.GeoCoordinates;

/**
 * Request payload for {@code POST /listings}. Defaults {@code mode} to {@code DONATE} when omitted;
 * ownership, status, remaining servings, and creation timestamp are assigned on the server.
 */
public record CreateListingRequest(
        @NotBlank @Size(max = 200) String foodName,
        @NotNull @Positive Integer servings,
        @NotNull FoodType foodType,
        @NotBlank @Size(max = 500) String pickupAddress,
        @NotNull Double pickupLatitude,
        @NotNull Double pickupLongitude,
        @NotNull OffsetDateTime pickupStartAt,
        @NotNull OffsetDateTime pickupEndAt,
        @NotNull OffsetDateTime safeTill,
        ListingMode mode,
        Integer discountedPriceInr,
        OffsetDateTime sellUntil,
        Integer originalPriceInr,
        OffsetDateTime preparedAt,
        Boolean autoDonate,
        @Positive Long preferredNgoId,
        @Size(max = 100000) String photoData) {

    public CreateListingRequest(String name, Integer count, FoodType type, String address,
            Double lat, Double lng, OffsetDateTime start, OffsetDateTime end, OffsetDateTime safe,
            ListingMode mode, Integer price, OffsetDateTime until) {
        this(name, count, type, address, lat, lng, start, end, safe, mode, price, until,
                null, null, null, null, null);
    }

    @AssertTrue(message = "Original price must exceed the discounted price for a sale")
    public boolean isOriginalPriceValid() {
        return originalPriceInr == null || (mode == ListingMode.SELL && discountedPriceInr != null
                && originalPriceInr > discountedPriceInr);
    }

    @AssertTrue(message = "Choose an NGO only for a direct donation")
    public boolean isNgoSelectionValid() {
        return preferredNgoId == null || mode == ListingMode.DONATE;
    }

    @AssertTrue(message = "Upload a JPEG thumbnail up to 640 x 640")
    public boolean isPhotoValid() {
        if (photoData == null) return true;
        String prefix = "data:image/jpeg;base64,";
        if (photoData.length() > 100000 || !photoData.startsWith(prefix)) return false;
        var reader = javax.imageio.ImageIO.getImageReadersByFormatName("JPEG").next();
        try (var input = new javax.imageio.stream.MemoryCacheImageInputStream(
                new java.io.ByteArrayInputStream(java.util.Base64.getDecoder().decode(photoData.substring(prefix.length()))))) {
            reader.setInput(input);
            return reader.getWidth(0) <= 640 && reader.getHeight(0) <= 640 && reader.read(0) != null;
        } catch (java.io.IOException | IllegalArgumentException ex) {
            return false;
        } finally {
            reader.dispose();
        }
    }

    private static final ZoneId PHASE1_PICKUP_ZONE = ZoneId.of("Asia/Kolkata");

    public CreateListingRequest {
        foodName = foodName == null ? null : foodName.trim();
        pickupAddress = pickupAddress == null ? null : pickupAddress.trim();
        autoDonate = autoDonate == null || autoDonate;
        mode = mode == null ? ListingMode.DONATE : mode;
    }

    public CreateListingRequest(
            String foodName,
            Integer servings,
            FoodType foodType,
            String pickupAddress,
            Double pickupLatitude,
            Double pickupLongitude,
            OffsetDateTime pickupStartAt,
            OffsetDateTime pickupEndAt,
            OffsetDateTime safeTill) {
        this(foodName, servings, foodType, pickupAddress, pickupLatitude, pickupLongitude,
                pickupStartAt, pickupEndAt, safeTill, ListingMode.DONATE, null, null);
    }

    @AssertTrue(message = "pickupLatitude must be between -90 and 90")
    public boolean isPickupLatitudeValid() {
        return GeoCoordinates.isValidLatitude(pickupLatitude);
    }

    @AssertTrue(message = "pickupLongitude must be between -180 and 180")
    public boolean isPickupLongitudeValid() {
        return GeoCoordinates.isValidLongitude(pickupLongitude);
    }

    @AssertTrue(message = "pickupStartAt must be before pickupEndAt")
    public boolean isPickupRangeOrdered() {
        return pickupStartAt == null
                || pickupEndAt == null
                || pickupStartAt.toInstant().isBefore(pickupEndAt.toInstant());
    }

    @AssertTrue(message = "pickupEndAt must be on or before safeTill")
    public boolean isPickupWithinSafeTill() {
        return pickupEndAt == null
                || safeTill == null
                || !pickupEndAt.toInstant().isAfter(safeTill.toInstant());
    }

    @AssertTrue(message = "pickupStartAt and pickupEndAt must fall on the same local date in Asia/Kolkata")
    public boolean isSameDayInKolkata() {
        if (pickupStartAt == null || pickupEndAt == null) {
            return true;
        }
        LocalDate startDate = pickupStartAt.toInstant().atZone(PHASE1_PICKUP_ZONE).toLocalDate();
        LocalDate endDate = pickupEndAt.toInstant().atZone(PHASE1_PICKUP_ZONE).toLocalDate();
        return startDate.equals(endDate);
    }

    @AssertTrue(message = "discountedPriceInr must be positive for SELL listings and omitted for DONATE listings")
    public boolean isDiscountedPriceValidForMode() {
        if (mode == ListingMode.SELL) {
            return discountedPriceInr != null && discountedPriceInr > 0;
        }
        return discountedPriceInr == null;
    }

    @AssertTrue(message = "sellUntil is required for SELL listings and omitted for DONATE listings")
    public boolean isSellUntilPresentForMode() {
        if (mode == ListingMode.SELL) {
            return sellUntil != null;
        }
        return sellUntil == null;
    }

    @AssertTrue(message = "sellUntil must satisfy pickupStartAt < sellUntil <= pickupEndAt")
    public boolean isSellUntilWithinPickupWindow() {
        if (mode != ListingMode.SELL || sellUntil == null || pickupStartAt == null || pickupEndAt == null) {
            return true;
        }
        var sell = sellUntil.toInstant();
        return pickupStartAt.toInstant().isBefore(sell) && !sell.isAfter(pickupEndAt.toInstant());
    }
}
