package com.foodsurplus.order;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * Request body for {@code POST /customer/orders}.
 */
public record CreateCustomerOrderRequest(
        @NotNull Long listingId,
        @NotNull @Min(1) Integer servings) {
}
