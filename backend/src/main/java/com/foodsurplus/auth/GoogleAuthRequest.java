package com.foodsurplus.auth;

import jakarta.validation.constraints.NotBlank;

import com.foodsurplus.user.UserRole;

/**
 * Request body for {@code POST /auth/google}.
 */
public record GoogleAuthRequest(
        @NotBlank String idToken,
        UserRole role) {

    public GoogleAuthRequest {
        idToken = idToken == null ? null : idToken.trim();
    }

    @Override
    public String toString() {
        return "GoogleAuthRequest[idToken=REDACTED, role=" + role + "]";
    }
}
