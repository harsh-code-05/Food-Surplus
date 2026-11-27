package com.foodsurplus.user;

/**
 * Database representation of an account row in {@code users}.
 */
public record UserRecord(
        Long id,
        String email,
        String passwordHash,
        String displayName,
        String phone,
        UserRole role,
        String googleSub) {

    @Override
    public String toString() {
        return "UserRecord[id=" + id + ", email=" + email + ", role=" + role + "]";
    }
}
