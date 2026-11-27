package com.foodsurplus.matching;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Optional;

/**
 * Computes the strictly positive overlap between a listing's pickup window and an NGO's daily
 * availability window in {@code Asia/Kolkata}.
 */
public final class PickupWindowOverlap {

    public static final ZoneId PICKUP_ZONE = ZoneId.of("Asia/Kolkata");

    private PickupWindowOverlap() {
    }

    public static Optional<TimeWindow> compute(
            Instant listingStart,
            Instant listingEnd,
            LocalTime ngoDailyStart,
            LocalTime ngoDailyEnd) {
        LocalDate listingDate = listingStart.atZone(PICKUP_ZONE).toLocalDate();
        Instant ngoStart = listingDate.atTime(ngoDailyStart).atZone(PICKUP_ZONE).toInstant();
        Instant ngoEnd = listingDate.atTime(ngoDailyEnd).atZone(PICKUP_ZONE).toInstant();

        Instant overlapStart = listingStart.isAfter(ngoStart) ? listingStart : ngoStart;
        Instant overlapEnd = listingEnd.isBefore(ngoEnd) ? listingEnd : ngoEnd;
        if (!overlapStart.isBefore(overlapEnd)) {
            return Optional.empty();
        }
        return Optional.of(new TimeWindow(overlapStart, overlapEnd));
    }

    public record TimeWindow(Instant start, Instant end) {
    }
}
