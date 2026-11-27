package com.foodsurplus.common;

/**
 * Shared validation helpers for geographic coordinates.
 */
public final class GeoCoordinates {

    private GeoCoordinates() {
    }

    public static boolean isValidLatitude(Double latitude) {
        return latitude == null || (Double.isFinite(latitude) && latitude >= -90.0 && latitude <= 90.0);
    }

    public static boolean isValidLongitude(Double longitude) {
        return longitude == null || (Double.isFinite(longitude) && longitude >= -180.0 && longitude <= 180.0);
    }
}
