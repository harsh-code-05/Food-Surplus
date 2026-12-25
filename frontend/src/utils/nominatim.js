import { isValidLocationCoords } from '../constants/locations';

const REQUEST_TIMEOUT_MS = 8000;

export function formatShortPlaceLabel(displayName) {
  const parts = displayName
    .split(',')
    .map((part) => part.trim())
    .filter(Boolean);
  if (parts.length === 0) return 'Selected location';
  if (parts.length === 1) return parts[0];
  return `${parts[0]}, ${parts[1]}`;
}

function withTimeoutSignal(externalSignal) {
  const controller = new AbortController();
  let timedOut = false;

  const onExternalAbort = () => controller.abort();
  if (externalSignal) {
    if (externalSignal.aborted) {
      controller.abort();
    } else {
      externalSignal.addEventListener('abort', onExternalAbort, { once: true });
    }
  }

  const timeoutId = window.setTimeout(() => {
    timedOut = true;
    controller.abort();
  }, REQUEST_TIMEOUT_MS);

  return {
    signal: controller.signal,
    didTimeout: () => timedOut,
    cleanup: () => {
      window.clearTimeout(timeoutId);
      externalSignal?.removeEventListener('abort', onExternalAbort);
    },
  };
}

export async function searchNominatimIndia(query, signal) {
  const trimmed = query.trim();
  if (trimmed.length < 2) {
    return [];
  }

  const url = new URL('https://nominatim.openstreetmap.org/search');
  url.searchParams.set('format', 'json');
  url.searchParams.set('countrycodes', 'in');
  url.searchParams.set('limit', '5');
  url.searchParams.set('q', trimmed);

  const timeout = withTimeoutSignal(signal);
  try {
    const response = await fetch(url.toString(), {
      signal: timeout.signal,
      headers: {
        Accept: 'application/json',
      },
    });

    if (response.status === 429) {
      throw new Error('Too many location searches right now — please wait a moment or use GPS.');
    }
    if (!response.ok) {
      throw new Error(`Location search failed (${response.status})`);
    }

    const raw = await response.json();
    return raw
      .map((item) => ({
        placeId: item.place_id,
        displayName: item.display_name,
        shortLabel: formatShortPlaceLabel(item.display_name),
        latitude: Number(item.lat),
        longitude: Number(item.lon),
      }))
      .filter((item) => isValidLocationCoords(item.latitude, item.longitude));
  } catch (err) {
    if (timeout.didTimeout()) {
      throw new Error('Location search timed out. Please try again or use GPS.');
    }
    throw err;
  } finally {
    timeout.cleanup();
  }
}

export async function reverseGeocodeNominatim(lat, lng, signal) {
  if (!isValidLocationCoords(lat, lng)) {
    return 'Current GPS location';
  }

  const url = new URL('https://nominatim.openstreetmap.org/reverse');
  url.searchParams.set('format', 'json');
  url.searchParams.set('lat', String(lat));
  url.searchParams.set('lon', String(lng));
  url.searchParams.set('zoom', '18');
  url.searchParams.set('addressdetails', '1');

  const timeout = withTimeoutSignal(signal);
  try {
    const response = await fetch(url.toString(), {
      signal: timeout.signal,
      headers: {
        Accept: 'application/json',
      },
    });

    if (!response.ok) {
      return 'Current GPS location';
    }

    const data = await response.json();
    const addr = data.address;
    if (addr) {
      const area =
        addr.neighbourhood ||
        addr.suburb ||
        addr.residential ||
        addr.quarter ||
        addr.road ||
        addr.village ||
        addr.hamlet ||
        addr.town ||
        addr.city_district;
      const city = addr.city || addr.town || addr.state_district || addr.county || addr.state;

      if (area && city && area.toLowerCase() !== city.toLowerCase()) {
        return `${area}, ${city}`;
      }
      if (area) return area;
      if (city) return city;
    }

    if (data.display_name && data.display_name.trim().length > 0) {
      return formatShortPlaceLabel(data.display_name);
    }

    return 'Current GPS location';
  } catch {
    return 'Current GPS location';
  } finally {
    timeout.cleanup();
  }
}
