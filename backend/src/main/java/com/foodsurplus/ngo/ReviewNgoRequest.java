package com.foodsurplus.ngo;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;

/**
 * Request body for {@code PATCH /admin/ngos/{id}/verification}.
 */
public record ReviewNgoRequest(@NotNull VerificationStatus status) {

    @AssertTrue(message = "status must be APPROVED or REJECTED")
    public boolean isReviewDecisionValid() {
        return status == null || status == VerificationStatus.APPROVED || status == VerificationStatus.REJECTED;
    }
}
