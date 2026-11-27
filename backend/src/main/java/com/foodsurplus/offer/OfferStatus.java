package com.foodsurplus.offer;

/**
 * Offer lifecycle states constrained by {@code donation_offers_status_check} in PostgreSQL.
 */
public enum OfferStatus {
    PENDING,
    ACCEPTED,
    DECLINED,
    EXPIRED,
    COLLECTED
}
