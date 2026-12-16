import { useEffect, useRef, useState } from 'react';
import L from 'leaflet';
import { Info, Loader2, LocateFixed, MapPin } from 'lucide-react';
import {
  DEFAULT_INDIA_LOCATION,
  formatCoarseLocationNotice,
  HIGH_ACCURACY_GEO_OPTIONS,
  isDefaultIndiaLocation,
  isValidLocationCoords,
  saveLastLocation,
  type LocationSelection,
} from '../constants/locations';
import { reverseGeocodeNominatim, type NominatimPlace } from '../utils/nominatim';
import { AreaSearchInput } from './AreaSearchInput';

export type LocationValue = LocationSelection;

interface LocationPickerProps {
  value: LocationValue;
  onChange: (next: LocationValue) => void;
  onAddressSuggestion?: (suggestedAddress: string) => void;
  fieldLabel?: string;
}

const PINE_PIN_ICON = L.divIcon({
  className: 'fs-leaflet-pin-wrap',
  html: `<svg width="28" height="36" viewBox="0 0 28 36" fill="none" xmlns="http://www.w3.org/2000/svg">
    <path d="M14 1C6.82 1 1 6.82 1 14C1 23.25 14 35 14 35C14 35 27 23.25 27 14C27 6.82 21.18 1 14 1Z" fill="#0F3D2E" stroke="#FFFFFF" stroke-width="2"/>
    <circle cx="14" cy="13.5" r="4.5" fill="#FFFFFF"/>
  </svg>`,
  iconSize: [28, 36],
  iconAnchor: [14, 35],
});

function isNearCoordinate(a: number, b: number): boolean {
  return Math.abs(a - b) < 1e-4;
}

export function LocationPicker({
  value,
  onChange,
  onAddressSuggestion,
  fieldLabel = 'Pickup pin & neighborhood',
}: LocationPickerProps) {
  const safeValue: LocationValue = isValidLocationCoords(value.latitude, value.longitude)
    ? value
    : DEFAULT_INDIA_LOCATION;

  const [geoError, setGeoError] = useState<string | null>(null);
  const [coarseNotice, setCoarseNotice] = useState<string | null>(null);
  const [isLocating, setIsLocating] = useState(false);

  const mapContainerRef = useRef<HTMLDivElement | null>(null);
  const mapInstanceRef = useRef<L.Map | null>(null);
  const markerRef = useRef<L.Marker | null>(null);
  const locationRequestIdRef = useRef(0);
  const onChangeRef = useRef(onChange);
  onChangeRef.current = onChange;

  // Initialize Leaflet map with OpenStreetMap tiles once on mount.
  useEffect(() => {
    const container = mapContainerRef.current;
    if (!container) return;

    const initialZoom = isDefaultIndiaLocation(safeValue) ? 5 : 14;
    const map = L.map(container, {
      center: [safeValue.latitude, safeValue.longitude],
      zoom: initialZoom,
      zoomControl: true,
      attributionControl: true,
    });

    L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {
      attribution: '&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors',
      maxZoom: 19,
    }).addTo(map);

    const marker = L.marker([safeValue.latitude, safeValue.longitude], {
      draggable: true,
      icon: PINE_PIN_ICON,
    }).addTo(map);

    map.on('click', (event: L.LeafletMouseEvent) => {
      locationRequestIdRef.current += 1;
      const nextLat = Number(event.latlng.lat.toFixed(5));
      const nextLng = Number(event.latlng.lng.toFixed(5));
      if (!isValidLocationCoords(nextLat, nextLng)) return;

      marker.setLatLng([nextLat, nextLng]);
      setGeoError(null);
      setCoarseNotice(null);
      const nextLoc: LocationValue = {
        latitude: nextLat,
        longitude: nextLng,
        label: 'Selected map pin',
      };
      saveLastLocation(nextLoc);
      onChangeRef.current(nextLoc);
    });

    marker.on('dragend', () => {
      locationRequestIdRef.current += 1;
      const pos = marker.getLatLng();
      const nextLat = Number(pos.lat.toFixed(5));
      const nextLng = Number(pos.lng.toFixed(5));
      if (!isValidLocationCoords(nextLat, nextLng)) return;

      setGeoError(null);
      setCoarseNotice(null);
      const nextLoc: LocationValue = {
        latitude: nextLat,
        longitude: nextLng,
        label: 'Selected map pin',
      };
      saveLastLocation(nextLoc);
      onChangeRef.current(nextLoc);
    });

    mapInstanceRef.current = map;
    markerRef.current = marker;

    const invalidate = () => {
      map.invalidateSize();
    };
    const rafId = window.requestAnimationFrame(invalidate);
    map.whenReady(invalidate);

    let resizeObserver: ResizeObserver | null = null;
    if (typeof ResizeObserver !== 'undefined') {
      resizeObserver = new ResizeObserver(invalidate);
      resizeObserver.observe(container);
    }

    return () => {
      window.cancelAnimationFrame(rafId);
      resizeObserver?.disconnect();
      map.remove();
      mapInstanceRef.current = null;
      markerRef.current = null;
    };
    // Initial center comes from initial safeValue; subsequent prop updates sync below.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  // Sync marker position and map center whenever search or GPS updates coordinates.
  useEffect(() => {
    const map = mapInstanceRef.current;
    const marker = markerRef.current;
    if (!map || !marker || !isValidLocationCoords(safeValue.latitude, safeValue.longitude)) return;

    const current = marker.getLatLng();
    if (!isNearCoordinate(current.lat, safeValue.latitude) || !isNearCoordinate(current.lng, safeValue.longitude)) {
      marker.setLatLng([safeValue.latitude, safeValue.longitude]);
      const targetZoom = isDefaultIndiaLocation(safeValue) ? 5 : Math.max(map.getZoom(), 14);
      map.setView([safeValue.latitude, safeValue.longitude], targetZoom, {
        animate: true,
      });
    }
  }, [safeValue]);

  function handleSelectSuggestion(place: NominatimPlace) {
    if (!isValidLocationCoords(place.latitude, place.longitude)) return;
    locationRequestIdRef.current += 1;
    setGeoError(null);
    setCoarseNotice(null);
    const nextLoc: LocationValue = {
      latitude: Number(place.latitude.toFixed(5)),
      longitude: Number(place.longitude.toFixed(5)),
      label: place.shortLabel,
    };
    saveLastLocation(nextLoc);
    onChange(nextLoc);
    onAddressSuggestion?.(place.displayName);
  }

  function handleUseCurrentLocation() {
    setGeoError(null);
    setCoarseNotice(null);
    if (!navigator.geolocation) {
      setGeoError('Browser geolocation is unavailable. Search an area above or tap the map.');
      return;
    }

    const requestId = ++locationRequestIdRef.current;
    setIsLocating(true);
    navigator.geolocation.getCurrentPosition(
      (position) => {
        if (locationRequestIdRef.current !== requestId) return;
        const lat = Number(position.coords.latitude.toFixed(5));
        const lng = Number(position.coords.longitude.toFixed(5));
        setIsLocating(false);

        if (!isValidLocationCoords(lat, lng)) {
          setGeoError('Invalid GPS coordinates received. Search an area or tap the map.');
          return;
        }

        setCoarseNotice(formatCoarseLocationNotice(position.coords.accuracy));

        const initialLoc: LocationValue = {
          latitude: lat,
          longitude: lng,
          label: 'Current GPS location',
        };
        saveLastLocation(initialLoc);
        onChange(initialLoc);

        void reverseGeocodeNominatim(lat, lng).then((resolvedLabel) => {
          if (locationRequestIdRef.current !== requestId) return;
          const resolvedLoc: LocationValue = {
            latitude: lat,
            longitude: lng,
            label: resolvedLabel,
          };
          saveLastLocation(resolvedLoc);
          onChangeRef.current(resolvedLoc);
        });
      },
      (geoErr) => {
        if (locationRequestIdRef.current !== requestId) return;
        setIsLocating(false);
        setCoarseNotice(null);
        setGeoError(
          geoErr.code === geoErr.PERMISSION_DENIED
            ? 'Location permission denied. Allow location access or drop a pin on the map.'
            : 'Unable to determine your GPS location. Search an area or tap the map.',
        );
      },
      HIGH_ACCURACY_GEO_OPTIONS,
    );
  }

  return (
    <div className="location-picker-box">
      <div className="location-picker-top">
        <span className="field-label">{fieldLabel}</span>
        <button
          type="button"
          className="btn btn-secondary btn-sm"
          onClick={handleUseCurrentLocation}
          disabled={isLocating}
        >
          {isLocating ? (
            <Loader2 size={14} className="spin" aria-hidden="true" />
          ) : (
            <LocateFixed size={14} strokeWidth={2.1} aria-hidden="true" />
          )}
          <span>{isLocating ? 'Locating...' : 'Use my current location'}</span>
        </button>
      </div>

      <AreaSearchInput
        placeholder="Search area, landmark, or city..."
        ariaLabel="Search area, landmark, or city"
        onSelect={handleSelectSuggestion}
        onError={setGeoError}
      />

      <div className="location-map-frame">
        <div
          ref={mapContainerRef}
          className="location-map-canvas"
          aria-label="Interactive pickup location map"
        />
      </div>

      <div className="location-picker-footer">
        <span className="location-pin-caption">
          <MapPin size={13} strokeWidth={2.2} aria-hidden="true" />
          <span>
            Pin set: <strong>{safeValue.label}</strong>
          </span>
        </span>
        <span className="refresh-note">Tap map or drag pin to adjust</span>
      </div>

      {coarseNotice && (
        <p className="location-accuracy-hint" role="status">
          <Info size={14} strokeWidth={2} style={{ flexShrink: 0 }} aria-hidden="true" />
          <span>{coarseNotice}</span>
        </p>
      )}

      {geoError && (
        <div className="alert alert-error" role="status">
          {geoError}
        </div>
      )}
    </div>
  );
}
