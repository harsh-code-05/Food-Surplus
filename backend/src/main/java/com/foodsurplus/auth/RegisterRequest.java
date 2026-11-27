package com.foodsurplus.auth;

import java.nio.charset.StandardCharsets;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import com.foodsurplus.common.EmailNormalizer;
import com.foodsurplus.user.UserRole;

/**
 * Payload for {@code POST /auth/register}. Normalizes email and trims text fields on binding.
 */
public record RegisterRequest(
        @NotBlank @Email @Size(max = 254) String email,
        @NotBlank @Size(min = 8, max = 72) String password,
        @NotBlank @Size(max = 150) String displayName,
        @Size(max = 30) String phone,
        @NotNull UserRole role) {

    public RegisterRequest {
        email = EmailNormalizer.normalize(email);
        displayName = displayName == null ? null : displayName.trim();
        phone = phone == null || phone.trim().isEmpty() ? null : phone.trim();
    }

    @AssertTrue(message = "password must not exceed 72 UTF-8 bytes")
    public boolean isPasswordWithinBcryptLimit() {
        return password == null || password.getBytes(StandardCharsets.UTF_8).length <= 72;
    }

    @Override
    public String toString() {
        return "RegisterRequest[email=" + email + ", displayName=" + displayName + ", role=" + role + "]";
    }
}
