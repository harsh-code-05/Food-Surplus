package com.foodsurplus.common;

import java.util.Locale;

/**
 * Normalizes email addresses consistently across registration, authentication, and admin bootstrap.
 */
public final class EmailNormalizer {

    private EmailNormalizer() {
    }

    public static String normalize(String email) {
        if (email == null) {
            return null;
        }
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
