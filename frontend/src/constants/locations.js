export const CUSTOMER_LOCATION_STORAGE_KEY = 'food_surplus_customer_location';
const LAST_LOCATION_STORAGE_KEY = 'food_surplus_last_location';

export const DEFAULT_INDIA_LOCATION = {
  latitude: 20.5937,
  longitude: 78.9629,
  label: 'India (search area, use GPS, or drop pin)',
};

export const HIGH_ACCURACY_GEO_OPTIONS = {
  enableHighAccuracy: true,
  timeout: 10000,
  maximumAge: 0,
};

export function formatCoarseLocationNotice(accuracyMeters) {
  if (typeof accuracyMeters !== 'number' || !Number.isFinite(accuracyMeters) || accuracyMeters <= 1000) {
    return null;
  }
  const approxKm = Math.max(1, Math.round(accuracyMeters / 1000));
  return `Approximate location (±${approxKm} km) detected by your browser. Search your exact area above for precise distance results.`;
}

export function isValidLocationCoords(lat, lng) {
  if (typeof lat !== 'number' || typeof lng !== 'number') {
    return false;
  }
  if (!Number.isFinite(lat) || !Number.isFinite(lng)) {
    return false;
  }
  if (lat < -90 || lat > 90 || lng < -180 || lng > 180) {
    return false;
  }
  // Reject uninitialized (0, 0) Null Island coordinates.
  if (Math.abs(lat) < 1e-6 && Math.abs(lng) < 1e-6) {
    return false;
  }
  return true;
}

export function isDefaultIndiaLocation(loc) {
  return (
    Math.abs(loc.latitude - DEFAULT_INDIA_LOCATION.latitude) < 1e-4 &&
    Math.abs(loc.longitude - DEFAULT_INDIA_LOCATION.longitude) < 1e-4
  );
}

export function getInitialLocation(storageKey = LAST_LOCATION_STORAGE_KEY) {
  try {
    const raw = localStorage.getItem(storageKey);
    if (!raw) return DEFAULT_INDIA_LOCATION;
    const parsed = JSON.parse(raw);
    if (
      isValidLocationCoords(parsed.latitude, parsed.longitude) &&
      typeof parsed.label === 'string' &&
      parsed.label.trim().length > 0
    ) {
      return {
        latitude: parsed.latitude,
        longitude: parsed.longitude,
        label: parsed.label.trim(),
      };
    }
  } catch {
    // Ignore storage read failures in restricted environments.
  }
  return DEFAULT_INDIA_LOCATION;
}

export function saveLastLocation(loc, storageKey = LAST_LOCATION_STORAGE_KEY) {
  if (!isValidLocationCoords(loc.latitude, loc.longitude)) {
    return;
  }
  try {
    localStorage.setItem(storageKey, JSON.stringify(loc));
  } catch {
    // Ignore storage write failures in restricted environments.
  }
}
