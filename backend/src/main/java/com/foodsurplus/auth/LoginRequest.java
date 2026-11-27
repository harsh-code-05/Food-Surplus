package com.foodsurplus.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

import com.foodsurplus.common.EmailNormalizer;

/**
 * Payload for {@code POST /auth/login}.
 */
public record LoginRequest(
        @NotBlank @Email String email,
        @NotBlank String password) {

    public LoginRequest {
        email = EmailNormalizer.normalize(email);
    }

    @Override
    public String toString() {
        return "LoginRequest[email=" + email + ", password=REDACTED]";
    }
}
