import { defaults, findMeals } from './mealSearch';
import './mealSearch.css';
import { useCallback, useEffect, useRef, useState } from 'react';
import {
  CheckCircle2,
  Clock,
  Info,
  Leaf,
  Loader2,
  LocateFixed,
  MapPin,
  Minus,
  Plus,
  Store,
  Timer,
  UtensilsCrossed,
} from 'lucide-react';
import { Link } from 'react-router-dom';
import { api, ApiClientError } from '../api/client';
import { AreaSearchInput } from '../components/AreaSearchInput';
import { CopyCodeButton } from '../components/CopyCodeButton';
import { DietBadge } from '../components/DietBadge';
import {
  CUSTOMER_LOCATION_STORAGE_KEY,
  formatCoarseLocationNotice,
  getInitialLocation,
  HIGH_ACCURACY_GEO_OPTIONS,
  isValidLocationCoords,
  saveLastLocation,
} from '../constants/locations';
import { useAuth } from '../context/AuthContext';
import {
  formatInr,
  formatIstDateTime,
  formatIstPickupWindow,
} from '../utils/format';
import { reverseGeocodeNominatim } from '../utils/nominatim';

const FIXED_RADIUS_KM = 15;

function formatGeolocationError(geoErr) {
  switch (geoErr.code) {
    case geoErr.PERMISSION_DENIED:
      return 'Location permission denied. Allow location access in your browser or search your area above.';
    case geoErr.TIMEOUT:
      return 'GPS lookup timed out. Please try again or search your area above.';
    case geoErr.POSITION_UNAVAILABLE:
    default:
      return 'Unable to determine your current position. Search your area or city above.';
  }
}

function timeLeft(deadline, now) {
  const minutes = Math.ceil((Date.parse(deadline) - now) / 60000);
  if (minutes < 60) return `${minutes} min left`;
  return `${Math.floor(minutes / 60)}h ${minutes % 60}m left`;
}

export function NearbyDiscoveryPage() {
  const { user } = useAuth();

  const [selectedLocation, setSelectedLocation] = useState(() =>
    getInitialLocation(CUSTOMER_LOCATION_STORAGE_KEY),
  );
  const [isLocating, setIsLocating] = useState(false);
  const locationRequestIdRef = useRef(0);

  const [listings, setListings] = useState([]);
  const [isLoading, setIsLoading] = useState(true);
  const [error, setError] = useState(null);
  const [locationError, setLocationError] = useState(null);
  const [coarseLocationNotice, setCoarseLocationNotice] = useState(null);

  const [quantities, setQuantities] = useState({});
  const [reservingListingId, setReservingListingId] = useState(null);
  const reservingRef = useRef(false);
  const fetchNearbyRequestIdRef = useRef(0);
  const [expanded, setExpanded] = useState(false);
  const [filters, setFilters] = useState(defaults);
  const [nowMs, setNowMs] = useState(() => Date.now());
  const [confirmedOrder, setConfirmedOrder] = useState(null);

  const fetchNearby = useCallback(async () => {
    const requestId = ++fetchNearbyRequestIdRef.current;
    if (!isValidLocationCoords(selectedLocation.latitude, selectedLocation.longitude)) {
      setListings([]);
      setIsLoading(false);
      setError('Select a valid location.');
      return;
    }

    setIsLoading(true);
    setError(null);
    try {
      const results = await api.getNearbyListings(
        selectedLocation.latitude,
        selectedLocation.longitude,
        FIXED_RADIUS_KM,
      );
      if (fetchNearbyRequestIdRef.current !== requestId) return;
      const strictlyWithinRadius = results.filter(
        (item) => Number.isFinite(item.distanceKm) && item.distanceKm <= FIXED_RADIUS_KM,
      );
      setListings(strictlyWithinRadius);
      setNowMs(Date.now());
      setQuantities((prev) => {
        const next = {};
        for (const item of strictlyWithinRadius) {
          const current = prev[item.listingId] ?? 1;
          next[item.listingId] = Math.min(Math.max(1, current), Math.max(1, item.remainingServings));
        }
        return next;
      });
    } catch (err) {
      if (fetchNearbyRequestIdRef.current === requestId) {
        setListings([]);
        setError(err instanceof ApiClientError ? err.message : 'Unable to load nearby listings.');
      }
    } finally {
      if (fetchNearbyRequestIdRef.current === requestId) {
        setIsLoading(false);
      }
    }
  }, [selectedLocation.latitude, selectedLocation.longitude]);

  useEffect(() => {
    void fetchNearby();
  }, [fetchNearby]);

  useEffect(() => {
    if (listings.length === 0) return;
    const intervalId = window.setInterval(() => {
      setNowMs(Date.now());
    }, 15_000);
    return () => window.clearInterval(intervalId);
  }, [listings.length]);

  function handleSelectAreaSuggestion(place) {
    locationRequestIdRef.current += 1;
    setLocationError(null);
    setCoarseLocationNotice(null);
    const nextLoc = {
      latitude: Number(place.latitude.toFixed(5)),
      longitude: Number(place.longitude.toFixed(5)),
      label: place.shortLabel,
    };
    saveLastLocation(nextLoc, CUSTOMER_LOCATION_STORAGE_KEY);
    setSelectedLocation(nextLoc);
  }

  function handleUseMyLocation() {
    setLocationError(null);
    setCoarseLocationNotice(null);
    if (!navigator.geolocation) {
      setLocationError('Geolocation is not supported in this browser. Search your area or city above.');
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
          setLocationError('Invalid GPS coordinates received. Search your area or city above.');
          return;
        }

        setCoarseLocationNotice(formatCoarseLocationNotice(position.coords.accuracy));

        const initialGpsLoc = {
          latitude: lat,
          longitude: lng,
          label: 'Current GPS location',
        };
        saveLastLocation(initialGpsLoc, CUSTOMER_LOCATION_STORAGE_KEY);
        setSelectedLocation(initialGpsLoc);

        void reverseGeocodeNominatim(lat, lng).then((resolvedLabel) => {
          if (locationRequestIdRef.current !== requestId) return;
          const resolvedLoc = {
            latitude: lat,
            longitude: lng,
            label: resolvedLabel,
          };
          saveLastLocation(resolvedLoc, CUSTOMER_LOCATION_STORAGE_KEY);
          setSelectedLocation(resolvedLoc);
        });
      },
      (geoErr) => {
        if (locationRequestIdRef.current !== requestId) return;
        setIsLocating(false);
        setCoarseLocationNotice(null);
        setLocationError(formatGeolocationError(geoErr));
      },
      HIGH_ACCURACY_GEO_OPTIONS,
    );
  }

  function updateQuantity(listingId, delta, maxServings) {
    setQuantities((prev) => {
      const current = prev[listingId] ?? 1;
      const clamped = Math.min(Math.max(1, current + delta), maxServings);
      return { ...prev, [listingId]: clamped };
    });
  }

  const { matches, total } = findMeals(listings, filters, nowMs);

  async function handleReserve(listing) {
    if (Date.now() >= Date.parse(listing.sellUntil) || Date.now() >= Date.parse(listing.pickupEndAt)) {
      setNowMs(Date.now());
      setError('This reservation window has closed. Please choose another meal.');
      return;
    }
    if (reservingRef.current) {
      return;
    }
    reservingRef.current = true;
    setError(null);
    setReservingListingId(listing.listingId);
    const servings = Math.min(Math.max(1, quantities[listing.listingId] ?? 1), listing.remainingServings);

    try {
      const order = await api.createCustomerOrder({
        listingId: listing.listingId,
        servings,
      });
      setConfirmedOrder(order);
      setQuantities((prev) => ({ ...prev, [listing.listingId]: 1 }));
      await fetchNearby();
    } catch (err) {
      setError(err instanceof ApiClientError ? err.message : 'Could not complete reservation.');
    } finally {
      reservingRef.current = false;
      setReservingListingId(null);
    }
  }

  const secondaryCta = !user
    ? { to: '/register', label: 'Partner your kitchen' }
    : user.role === 'PROVIDER'
      ? { to: '/provider', label: 'Provider Dashboard' }
      : user.role === 'NGO'
        ? { to: '/ngo', label: 'NGO Offers' }
        : user.role === 'ADMIN'
          ? { to: '/admin', label: 'Admin Queue' }
          : { to: '/orders', label: 'My Orders' };

  function handleFocusAreaSearch() {
    const searchSection = document.getElementById('nearby-meals-search');
    const searchInput = searchSection?.querySelector('input');
    if (searchInput) {
      const prefersReducedMotion = window.matchMedia?.('(prefers-reduced-motion: reduce)').matches;
      searchSection.scrollIntoView({ behavior: prefersReducedMotion ? 'auto' : 'smooth', block: 'start' });
      searchInput.focus({ preventScroll: true });
    }
  }

  return (
    <div>
      <header className="page-header market-heading market-heading-compact">
        <h1 className="page-title">What’s cooking nearby?</h1>
        <p className="page-subtitle">
          Reserve a discounted meal. Pay at the counter and show your 6-character pickup code.
        </p>
      </header>

      <section id="nearby-meals-search" className="location-bar" aria-label="Search location">
        <div className="discovery-search-row discovery-search-row-fixed">
          <AreaSearchInput
            placeholder="Search area, landmark, or city..."
            ariaLabel="Search area, landmark, or city"
            onSelect={handleSelectAreaSuggestion}
            onError={setLocationError}
          />

          <button
            type="button"
            className="btn btn-secondary nearby-locate-btn"
            onClick={handleUseMyLocation}
            disabled={isLocating}
          >
            {isLocating ? (
              <Loader2 size={15} className="spin" aria-hidden="true" />
            ) : (
              <LocateFixed size={15} strokeWidth={2.1} aria-hidden="true" />
            )}
            <span>{isLocating ? 'Locating...' : 'Use my current location'}</span>
          </button>
        </div>

        <div className="location-meta">
          <span>
            Showing surplus meals near <strong>{selectedLocation.label}</strong>
          </span>
          {!isLoading && total > 0 && (
            <strong className="tabular-nums">
              <span role="status">
                {matches.length} of {total} nearby meals
              </span>
            </strong>
          )}
        </div>

        {locationError && (
          <div className="alert alert-error" role="status">
            {locationError}
          </div>
        )}
      </section>

      {coarseLocationNotice && (
        <p className="location-accuracy-hint location-accuracy-hint-below" role="status">
          <Info size={14} strokeWidth={2} style={{ flexShrink: 0 }} aria-hidden="true" />
          <span>{coarseLocationNotice}</span>
        </p>
      )}

      {confirmedOrder && (
        <section className="confirm-banner" aria-live="polite">
          <div className="confirm-details">
            <div className="confirm-title">
              <CheckCircle2 size={18} strokeWidth={2.2} aria-hidden="true" />
              <span>Reservation confirmed — {confirmedOrder.foodName}</span>
            </div>
            <div className="confirm-meta">
              <Store size={14} strokeWidth={2} aria-hidden="true" />
              <span>
                {confirmedOrder.restaurantName} ·{' '}
                <span className="tabular-nums">
                  {confirmedOrder.servings} {confirmedOrder.servings === 1 ? 'serving' : 'servings'} (
                  {formatInr(confirmedOrder.totalPriceInr)})
                </span>
              </span>
            </div>
            <div className="confirm-meta">
              <MapPin size={14} strokeWidth={2} aria-hidden="true" />
              <span>
                <strong>Pickup address:</strong> {confirmedOrder.pickupAddress}
              </span>
            </div>
            <div className="confirm-meta">
              <Clock size={14} strokeWidth={2} aria-hidden="true" />
              <span>
                <strong>Pickup window:</strong>{' '}
                {formatIstPickupWindow(confirmedOrder.pickupStartAt, confirmedOrder.pickupEndAt)}
              </span>
            </div>
          </div>

          <div className="confirm-code-block">
            <div className="pickup-code-box">
              <span className="pickup-code-label">Pickup Code</span>
              <span className="pickup-code-value">{confirmedOrder.pickupCode}</span>
            </div>
            <CopyCodeButton code={confirmedOrder.pickupCode} />
            <Link to="/orders" className="btn btn-secondary btn-sm">
              My Orders
            </Link>
          </div>
        </section>
      )}

      {error && (
        <div className="alert alert-error" role="alert" style={{ marginBottom: '24px' }}>
          {error}
        </div>
      )}

      {total > 0 && (
        <section className={expanded ? 'meal-search expanded' : 'meal-search'} aria-label="Filter nearby meals">
          <button
            className="compact-filter"
            type="button"
            aria-expanded={expanded}
            onClick={() => setExpanded((v) => !v)}
          >
            {expanded ? 'Hide filters' : 'Filters & sort'}
            {filters.budget || filters.diet || filters.sort !== 'distance' ? ' •' : ''}
          </button>
          <label>
            Search meals
            <input
              className="input"
              type="search"
              placeholder="Dish or restaurant"
              value={filters.query}
              onChange={(e) => setFilters({ ...filters, query: e.target.value })}
            />
          </label>
          <label>
            Food type
            <select
              className="input"
              value={filters.diet}
              onChange={(e) => setFilters({ ...filters, diet: e.target.value })}
            >
              <option value="">All types</option>
              <option value="VEG">Veg</option>
              <option value="NON_VEG">Non-veg</option>
            </select>
          </label>
          <label>
            Max ₹ / serving
            <input
              className="input"
              type="text"
              inputMode="numeric"
              placeholder="Any price"
              value={filters.budget}
              onChange={(e) => {
                if (/^\d{0,10}$/.test(e.target.value)) setFilters({ ...filters, budget: e.target.value });
              }}
            />
          </label>
          <label>
            Sort by
            <select
              className="input"
              value={filters.sort}
              onChange={(e) => setFilters({ ...filters, sort: e.target.value })}
            >
              <option value="distance">Nearest first</option>
              <option value="price">Lowest price</option>
              <option value="pickup">Earliest pickup</option>
              <option value="closing">Sale ending soon</option>
            </select>
          </label>
          <button className="btn btn-secondary" onClick={() => setFilters(defaults)}>
            Reset filters
          </button>
        </section>
      )}

      {isLoading ? (
        <div className="listings-grid" aria-busy="true" aria-label="Loading nearby food">
          {[1, 2, 3].map((idx) => (
            <div key={idx} className="card skeleton-card">
              <div className="skeleton-line skeleton-line-lg" />
              <div className="skeleton-line skeleton-line-sm" />
              <div className="skeleton-line" />
              <div className="skeleton-line skeleton-line-sm" />
            </div>
          ))}
        </div>
      ) : total === 0 && error ? null : total > 0 && matches.length === 0 ? (
        <div className="card empty-state" role="status">
          <h2 className="empty-title">No meals match your filters</h2>
          <p>Try a higher budget or reset the filters to see all nearby meals.</p>
        </div>
      ) : total === 0 ? (
        <div className="card empty-state" role="status">
          <div className="empty-icon-circle" aria-hidden="true">
            <UtensilsCrossed size={22} strokeWidth={1.8} />
          </div>
          <h2 className="empty-title">
            {selectedLocation.label
              ? `No surplus meals listed near ${selectedLocation.label} yet`
              : 'No surplus meals nearby right now'}
          </h2>
          <p className="empty-subtitle">
            Partner kitchens post active sell windows throughout the day. Try searching another area
            or switching to your current location.
          </p>
          <div className="empty-actions">
            <button
              type="button"
              className="btn btn-primary btn-sm"
              onClick={handleFocusAreaSearch}
            >
              Search another area
            </button>
            <button
              type="button"
              className="btn btn-secondary btn-sm"
              onClick={handleUseMyLocation}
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
        </div>
      ) : (
        <div className="listings-grid">
          {matches.map((listing) => {
            const quantity = quantities[listing.listingId] ?? 1;
            const totalInr = quantity * listing.discountedPriceInr;
            const isReservingThis = reservingListingId === listing.listingId;
            const isAnyReserving = reservingListingId !== null;
            const isSoldOut = listing.remainingServings <= 0;
            const isExpired = nowMs >= new Date(listing.sellUntil).getTime();
            const isUnavailable = isSoldOut || isExpired;

            return (
              <article key={listing.listingId} className="card listing-card">
                {listing.photoData && (
                  <img className="meal-photo" loading="lazy" src={listing.photoData} alt={listing.foodName} />
                )}
                <div className="listing-card-strip">
                  <div className="listing-strip-kitchen" title={listing.restaurantName}>
                    <Store size={14} strokeWidth={2} aria-hidden="true" />
                    <span>{listing.restaurantName}</span>
                  </div>

                  <div className="listing-strip-right">
                    <DietBadge foodType={listing.foodType} />
                  </div>
                </div>

                <div className="listing-card-body">
                  <div className="form-stack" style={{ gap: '14px' }}>
                    <h2 className="listing-food-name">{listing.foodName}</h2>

                    <small>
                      {listing.preparedAt && <>Prepared {formatIstDateTime(listing.preparedAt)} · </>}
                      Seller-declared safe until {formatIstDateTime(listing.safeTill)}
                    </small>
                    <div className="listing-price-row">
                      <span className="listing-price">
                        {formatInr(listing.discountedPriceInr)}{' '}
                        <span className="listing-price-unit">/ serving</span>
                        {listing.originalPriceInr && (
                          <span className="savings">
                            <s>{formatInr(listing.originalPriceInr)}</s>
                            {Number(((1 - listing.discountedPriceInr / listing.originalPriceInr) * 100).toFixed(1))}% off
                          </span>
                        )}
                      </span>
                      <span className={`servings-badge${isUnavailable ? ' status-neutral' : ''}`}>
                        {isSoldOut ? 'Sold out' : isExpired ? 'Window ended' : `${listing.remainingServings} left`}
                      </span>
                    </div>

                    <div className="listing-schedule">
                      <div className="schedule-line">
                        <span className="schedule-label">
                          <Clock size={14} strokeWidth={2} aria-hidden="true" />
                          <span>Pickup</span>
                        </span>
                        <span className="tabular-nums">
                          {formatIstPickupWindow(listing.pickupStartAt, listing.pickupEndAt)}
                        </span>
                      </div>

                      <div className="schedule-line">
                        <span className="schedule-label">Reserve by</span>
                        <span className="urgency-chip">
                          <Timer size={13} strokeWidth={2.2} aria-hidden="true" />
                          <span>
                            {formatIstDateTime(listing.sellUntil)} · {timeLeft(listing.sellUntil, nowMs)}
                          </span>
                        </span>
                      </div>
                    </div>
                  </div>

                  {isUnavailable ? (
                    <div className="role-notice">{isSoldOut ? 'All servings reserved' : 'Sell window ended'}</div>
                  ) : !user ? (
                    <div className="reserve-bar">
                      <Link to="/login" className="btn btn-secondary btn-full">
                        Sign in as Customer to reserve
                      </Link>
                    </div>
                  ) : user.role !== 'CUSTOMER' ? (
                    <div className="role-notice">Sign in with a Customer account to reserve</div>
                  ) : (
                    <div className="reserve-bar">
                      <div className="stepper" aria-label={`Quantity for ${listing.foodName}`}>
                        <button
                          type="button"
                          className="stepper-btn"
                          aria-label="Decrease servings"
                          disabled={quantity <= 1 || isAnyReserving}
                          onClick={() => updateQuantity(listing.listingId, -1, listing.remainingServings)}
                        >
                          <Minus size={14} strokeWidth={2.3} aria-hidden="true" />
                        </button>
                        <span className="stepper-value">{quantity}</span>
                        <button
                          type="button"
                          className="stepper-btn"
                          aria-label="Increase servings"
                          disabled={quantity >= listing.remainingServings || isAnyReserving}
                          onClick={() => updateQuantity(listing.listingId, 1, listing.remainingServings)}
                        >
                          <Plus size={14} strokeWidth={2.3} aria-hidden="true" />
                        </button>
                      </div>

                      <button
                        type="button"
                        className="btn btn-primary reserve-action tabular-nums"
                        disabled={isAnyReserving}
                        aria-busy={isReservingThis}
                        onClick={() => void handleReserve(listing)}
                      >
                        {isReservingThis ? (
                          <>
                            <Loader2 size={15} className="spin" aria-hidden="true" />
                            <span>{`Reserving ${quantity}...`}</span>
                          </>
                        ) : (
                          `Reserve ${quantity} · ${formatInr(totalInr)}`
                        )}
                      </button>
                    </div>
                  )}
                </div>
              </article>
            );
          })}
        </div>
      )}
    </div>
  );
}
