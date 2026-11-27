package com.foodsurplus.auth;

import com.foodsurplus.user.UserRecord;
import com.foodsurplus.user.UserRole;

/**
 * Public account summary excluding password hashes.
 */
public record UserResponse(
        Long id,
        String email,
        String displayName,
        String phone,
        UserRole role) {

    public static UserResponse from(UserRecord user) {
        return new UserResponse(user.id(), user.email(), user.displayName(), user.phone(), user.role());
    }
}
