package com.foodsurplus.listing;

/**
 * Listing lifecycle states constrained by {@code listings_status_check} in PostgreSQL.
 */
public enum ListingStatus {
    OPEN,
    COMPLETED,
    CANCELLED,
    EXPIRED
}
