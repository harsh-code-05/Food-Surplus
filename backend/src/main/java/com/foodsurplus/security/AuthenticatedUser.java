package com.foodsurplus.security;

import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import com.foodsurplus.common.ApiException;

/**
 * Extracts verified account identity from Spring Security's JWT authentication token.
 */
public final class AuthenticatedUser {

    private AuthenticatedUser() {
    }

    public static long extractUserId(JwtAuthenticationToken authentication) {
        if (authentication == null || authentication.getToken() == null) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }
        try {
            long userId = Long.parseLong(authentication.getToken().getSubject());
            if (userId <= 0) {
                throw new ApiException(HttpStatus.UNAUTHORIZED, "Invalid authentication subject");
            }
            return userId;
        } catch (NumberFormatException ex) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Invalid authentication subject");
        }
    }
}
