package com.foodsurplus.auth;

/**
 * Verified identity claims extracted from a Google ID token.
 */
public record GoogleUserClaims(
        String sub,
        String email,
        boolean emailVerified,
        String displayName) {
}
