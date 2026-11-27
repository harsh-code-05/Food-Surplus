package com.foodsurplus.order;

import java.util.Locale;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Request body for {@code POST /provider/listings/{listingId}/orders/verify-pickup}.
 * Trims and uppercases {@code pickupCode} on binding.
 */
public record VerifyPickupRequest(
        @NotBlank @Size(max = 20) String pickupCode) {

    public VerifyPickupRequest {
        pickupCode = pickupCode == null ? null : pickupCode.trim().toUpperCase(Locale.ROOT);
    }
}
