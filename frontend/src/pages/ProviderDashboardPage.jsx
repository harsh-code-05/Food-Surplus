import { useCallback, useEffect, useRef, useState } from 'react';
import {
  Building2,
  CheckCircle2,
  Clock,
  HeartHandshake,
  KeyRound,
  Mail,
  MapPin,
  Package,
  Phone,
  Plus,
  RefreshCw,
  ShoppingBag,
  UtensilsCrossed,
} from 'lucide-react';
import { api } from '../api/client';
import { KitchenProfile } from '../components/KitchenProfile';
import { DietBadge } from '../components/DietBadge';
import { LocationPicker } from '../components/LocationPicker';
import {
  getInitialLocation,
  isDefaultIndiaLocation,
  isValidLocationCoords,
} from '../constants/locations';
import {
  formatApiError,
  formatInr,
  formatIstDateTime,
  formatIstPickupWindow,
  getDefaultListingIstSchedule,
  toIstIsoString,
} from '../utils/format';

function listingStatusClass(status) {
  switch (status) {
    case 'COMPLETED':
      return 'status-pill status-approved';
    case 'OPEN':
      return 'status-pill status-pending';
    case 'EXPIRED':
    case 'CANCELLED':
    default:
      return 'status-pill status-neutral';
  }
}

export function ProviderDashboardPage() {
  const [listings, setListings] = useState([]);
  const [isLoading, setIsLoading] = useState(true);
  const [error, setError] = useState(null);
  const [actionBanner, setActionBanner] = useState(null);

  const [initialSchedule] = useState(() => getDefaultListingIstSchedule());
  const [mode, setMode] = useState('DONATE');
  const [original, setOriginal] = useState('');
  const [prepared, setPrepared] = useState('');
  const [autoDonate, setAutoDonate] = useState(true);
  const [photo, setPhoto] = useState('');
  const [processing, setProcessing] = useState(false);
  const [choices, setChoices] = useState(null);
  const [preferred, setPreferred] = useState('');

  async function resizePhoto(file) {
    setPhoto('');
    setProcessing(true);
    setFormError(null);
    try {
      if (!['image/png', 'image/jpeg', 'image/webp'].includes(file.type) || file.size > 5000000) {
        throw new Error();
      }
      const image = await createImageBitmap(file);
      const canvas = document.createElement('canvas');
      const scale = Math.min(1, 480 / Math.max(image.width, image.height));
      canvas.width = Math.max(1, Math.round(image.width * scale));
      canvas.height = Math.max(1, Math.round(image.height * scale));
      canvas.getContext('2d').drawImage(image, 0, 0, canvas.width, canvas.height);
      image.close();
      for (const quality of [0.8, 0.6, 0.4]) {
        const data = canvas.toDataURL('image/jpeg', quality);
        if (data.length <= 100000) {
          setPhoto(data);
          return;
        }
      }
      throw new Error();
    } catch {
      setFormError('Choose a smaller JPEG, PNG or WebP food photo (up to 5 MB).');
    } finally {
      setProcessing(false);
    }
  }

  const [foodName, setFoodName] = useState('');
  const [foodType, setFoodType] = useState('VEG');
  const [servings, setServings] = useState('25');
  const [pickupAddress, setPickupAddress] = useState('');
  const [autoFilledAddress, setAutoFilledAddress] = useState('');
  const [location, setLocation] = useState(() => getInitialLocation());
  const [pickupDate, setPickupDate] = useState(initialSchedule.pickupDate);
  const [pickupStart, setPickupStart] = useState(initialSchedule.pickupStart);
  const [pickupEnd, setPickupEnd] = useState(initialSchedule.pickupEnd);
  const [safeTill, setSafeTill] = useState(initialSchedule.safeTill);
  const [discountedPriceInr, setDiscountedPriceInr] = useState('80');
  const [sellUntil, setSellUntil] = useState(initialSchedule.sellUntil);
  const [formError, setFormError] = useState(null);
  const [isSubmitting, setIsSubmitting] = useState(false);

  const [completingId, setCompletingId] = useState(null);
  const [ngoCodes, setNgoCodes] = useState({});
  const [pickupCodes, setPickupCodes] = useState({});
  const [verifyingId, setVerifyingId] = useState(null);
  const [verifyFeedback, setVerifyFeedback] = useState({});

  const fetchListingsRequestIdRef = useRef(0);
  const submittingRef = useRef(false);
  const completingRef = useRef(false);
  const verifyingRef = useRef(false);

  const fetchListings = useCallback(async () => {
    const requestId = ++fetchListingsRequestIdRef.current;
    setIsLoading(true);
    setError(null);
    try {
      const data = await api.getProviderListings();
      if (fetchListingsRequestIdRef.current === requestId) {
        setListings(data);
      }
    } catch (err) {
      if (fetchListingsRequestIdRef.current === requestId) {
        setError(formatApiError(err, 'Unable to load your listings.'));
      }
    } finally {
      if (fetchListingsRequestIdRef.current === requestId) {
        setIsLoading(false);
      }
    }
  }, []);

  useEffect(() => {
    void fetchListings();
  }, [fetchListings]);

  useEffect(() => {
    setChoices(null);
    setPreferred('');
  }, [mode, servings, foodType, location.latitude, location.longitude, pickupDate, pickupStart, pickupEnd]);

  async function handleCreateSubmit(event, preview = false) {
    event.preventDefault();
    if (submittingRef.current || processing) return;
    setFormError(null);
    setActionBanner(null);

    const trimmedFoodName = foodName.trim();
    const trimmedAddress = pickupAddress.trim();
    const servingsNum = Number(servings);

    if (!trimmedFoodName) {
      setFormError('Food name is required.');
      return;
    }
    if (!Number.isInteger(servingsNum) || servingsNum <= 0) {
      setFormError('Servings must be a positive whole number.');
      return;
    }
    if (!trimmedAddress) {
      setFormError('Pickup address is required.');
      return;
    }
    if (!isValidLocationCoords(location.latitude, location.longitude) || isDefaultIndiaLocation(location)) {
      setFormError('Please set your pickup location using area search, GPS, or the map pin.');
      return;
    }
    if (!pickupDate || !pickupStart || !pickupEnd || !safeTill) {
      setFormError('Please provide the pickup date, pickup window, and safe-till time.');
      return;
    }
    if (pickupStart >= pickupEnd) {
      setFormError('Pickup start time must be earlier than pickup end time.');
      return;
    }
    if (pickupEnd > safeTill) {
      setFormError('Safe-till time must be at or after the pickup end time.');
      return;
    }

    const payload = {
      foodName: trimmedFoodName,
      servings: servingsNum,
      foodType,
      pickupAddress: trimmedAddress,
      pickupLatitude: location.latitude,
      pickupLongitude: location.longitude,
      pickupStartAt: toIstIsoString(pickupDate, pickupStart),
      pickupEndAt: toIstIsoString(pickupDate, pickupEnd),
      safeTill: toIstIsoString(pickupDate, safeTill),
      mode,
    };

    if (photo) payload.photoData = photo;
    if (prepared) payload.preparedAt = prepared + ':00+05:30';
    if (mode === 'DONATE' && preferred && !preview) payload.preferredNgoId = Number(preferred);
    if (mode === 'SELL') {
      const priceNum = Number(discountedPriceInr);
      if (!Number.isFinite(priceNum) || priceNum <= 0) {
        setFormError('Discounted price in INR must be a positive amount.');
        return;
      }
      if (!sellUntil) {
        setFormError('Sell-until time is required for SELL listings.');
        return;
      }
      if (sellUntil <= pickupStart || sellUntil > pickupEnd) {
        setFormError('Sell-until time must be strictly after pickup start and no later than pickup end.');
        return;
      }
      if (!Number.isInteger(priceNum) || !Number.isInteger(Number(original)) || Number(original) <= priceNum) {
        setFormError('Enter whole rupees. Original price must exceed the discounted price.');
        return;
      }
      payload.originalPriceInr = Number(original);
      payload.autoDonate = autoDonate;
      payload.discountedPriceInr = priceNum;
      payload.sellUntil = toIstIsoString(pickupDate, sellUntil);
    }

    submittingRef.current = true;
    setIsSubmitting(true);
    try {
      if (preview) {
        setPreferred('');
        setChoices(await api.nearbyNgos({ ...payload, photoData: undefined }));
        return;
      }
      const created = await api.createListing(payload);
      setOriginal('');
      setPhoto('');
      setPrepared('');
      setPreferred('');
      setChoices(null);
      setFoodName('');
      const nextSchedule = getDefaultListingIstSchedule();
      setPickupDate(nextSchedule.pickupDate);
      setPickupStart(nextSchedule.pickupStart);
      setPickupEnd(nextSchedule.pickupEnd);
      setSafeTill(nextSchedule.safeTill);
      setSellUntil(nextSchedule.sellUntil);

      setActionBanner(
        created.mode === 'DONATE'
          ? `Donation listing "${created.foodName}" published. Check the listing for matching updates.`
          : `Sale listing "${created.foodName}" published for nearby customers at ${formatInr(created.discountedPriceInr ?? 0)} per serving.`,
      );
      await fetchListings();
    } catch (err) {
      setFormError(formatApiError(err, 'Could not create listing. Please check the fields and try again.'));
    } finally {
      submittingRef.current = false;
      setIsSubmitting(false);
    }
  }

  async function handleConfirmCollection(event, listing) {
    event.preventDefault();
    if (completingRef.current) return;
    const rawCode = (ngoCodes[listing.id] ?? '').trim().toUpperCase();
    if (!rawCode) {
      setVerifyFeedback((prev) => ({
        ...prev,
        [listing.id]: { kind: 'error', message: 'Enter the 6-character NGO pickup code.' },
      }));
      return;
    }

    completingRef.current = true;
    setError(null);
    setActionBanner(null);
    setCompletingId(listing.id);
    setVerifyFeedback((prev) => {
      const next = { ...prev };
      delete next[listing.id];
      return next;
    });

    try {
      const updated = await api.completeProviderListing(listing.id, { pickupCode: rawCode });
      setNgoCodes((prev) => ({ ...prev, [listing.id]: '' }));
      setActionBanner(`Collection verified and completed for "${updated.foodName}".`);
      setVerifyFeedback((prev) => ({
        ...prev,
        [listing.id]: {
          kind: 'success',
          message: `Verified NGO handoff — ${updated.matchedNgo?.offerStatus ?? 'COLLECTED'}.`,
        },
      }));
      await fetchListings();
    } catch (err) {
      setVerifyFeedback((prev) => ({
        ...prev,
        [listing.id]: {
          kind: 'error',
          message: formatApiError(err, 'Unable to verify NGO pickup code.'),
        },
      }));
    } finally {
      completingRef.current = false;
      setCompletingId(null);
    }
  }

  async function handleVerifyPickup(event, listingId) {
    event.preventDefault();
    if (verifyingRef.current) return;
    const rawCode = (pickupCodes[listingId] ?? '').trim().toUpperCase();
    if (!rawCode) {
      setVerifyFeedback((prev) => ({
        ...prev,
        [listingId]: { kind: 'error', message: 'Enter the 6-character customer pickup code.' },
      }));
      return;
    }

    verifyingRef.current = true;
    setVerifyingId(listingId);
    setVerifyFeedback((prev) => {
      const next = { ...prev };
      delete next[listingId];
      return next;
    });

    try {
      const order = await api.verifyPickupCode(listingId, { pickupCode: rawCode });
      setPickupCodes((prev) => ({ ...prev, [listingId]: '' }));
      setVerifyFeedback((prev) => ({
        ...prev,
        [listingId]: {
          kind: 'success',
          message: `Verified Order #${order.orderId} (${order.servings} serving${order.servings === 1 ? '' : 's'}) — ${order.status}.`,
        },
      }));
      await fetchListings();
    } catch (err) {
      setVerifyFeedback((prev) => ({
        ...prev,
        [listingId]: {
          kind: 'error',
          message: formatApiError(err, 'Unable to verify pickup code.'),
        },
      }));
    } finally {
      verifyingRef.current = false;
      setVerifyingId(null);
    }
  }

  const totalCount = listings.length;
  const openCount = listings.filter((item) => item.status === 'OPEN').length;
  const completedCount = listings.filter((item) => item.status === 'COMPLETED').length;

  return (
    <div>
      <div className="dashboard-header-row">
        <div className="page-header">
          <h1 className="page-title">Your kitchen</h1>
          <p className="page-subtitle">
            Publish surplus meals for NGO donation or discounted pickup, and verify customer or NGO handoffs.
          </p>
        </div>

        <div className="dashboard-actions">
          <button
            type="button"
            className="btn btn-secondary btn-sm"
            onClick={() => void fetchListings()}
            disabled={isLoading}
          >
            <RefreshCw size={14} strokeWidth={2} aria-hidden="true" />
            <span>Refresh</span>
          </button>
        </div>
      </div>

      <KitchenProfile
        location={location}
        address={pickupAddress}
        usePickup={(address, point) => {
          setPickupAddress(address);
          setLocation(point);
        }}
      />

      <section className="kpi-grid" aria-label="Provider summary metrics">
        <div className="card kpi-card">
          <span className="kpi-icon" aria-hidden="true">
            <Package size={20} strokeWidth={2} />
          </span>
          <div className="kpi-meta">
            <span className="kpi-label">Total Listings</span>
            <span className="kpi-value">{isLoading ? '—' : totalCount}</span>
          </div>
        </div>

        <div className="card kpi-card">
          <span className="kpi-icon kpi-icon-amber" aria-hidden="true">
            <Clock size={20} strokeWidth={2} />
          </span>
          <div className="kpi-meta">
            <span className="kpi-label">Open</span>
            <span className="kpi-value">{isLoading ? '—' : openCount}</span>
          </div>
        </div>

        <div className="card kpi-card">
          <span className="kpi-icon kpi-icon-accent" aria-hidden="true">
            <CheckCircle2 size={20} strokeWidth={2} />
          </span>
          <div className="kpi-meta">
            <span className="kpi-label">Completed</span>
            <span className="kpi-value">{isLoading ? '—' : completedCount}</span>
          </div>
        </div>
      </section>

      {actionBanner && (
        <div className="alert alert-success" role="status" style={{ marginBottom: '20px' }}>
          {actionBanner}
        </div>
      )}

      {error && (
        <div className="alert alert-error" role="alert" style={{ marginBottom: '20px' }}>
          {error}
        </div>
      )}

      <div className="provider-split-layout">
        <aside className="provider-form-sticky">
          <section className="card form-panel" aria-label="Create surplus food listing">
            <div className="form-panel-header">
              <div>
                <h2 className="form-panel-title">Create listing</h2>
                <span className="refresh-note">IST (+05:30) same-day schedule</span>
              </div>
            </div>

            <form className="form-stack" onSubmit={(e) => void handleCreateSubmit(e)} noValidate>
              {formError && (
                <div className="alert alert-error" role="alert">
                  {formError}
                </div>
              )}

              <div className="field">
                <span className="field-label">Distribution mode</span>
                <div className="segmented-2" role="radiogroup" aria-label="Listing mode">
                  <button
                    type="button"
                    role="radio"
                    aria-checked={mode === 'DONATE'}
                    className={`role-option${mode === 'DONATE' ? ' role-option-selected' : ''}`}
                    onClick={() => setMode('DONATE')}
                  >
                    <HeartHandshake size={15} strokeWidth={2} aria-hidden="true" />
                    <span>DONATE</span>
                  </button>
                  <button
                    type="button"
                    role="radio"
                    aria-checked={mode === 'SELL'}
                    className={`role-option${mode === 'SELL' ? ' role-option-selected' : ''}`}
                    onClick={() => setMode('SELL')}
                  >
                    <ShoppingBag size={15} strokeWidth={2} aria-hidden="true" />
                    <span>SELL</span>
                  </button>
                </div>
              </div>

              <div className="field">
                <label className="field-label" htmlFor="listing-food-name">
                  Food name
                </label>
                <input
                  id="listing-food-name"
                  className="input"
                  type="text"
                  maxLength={150}
                  placeholder="e.g. Veg Biryani & Raita Trays"
                  value={foodName}
                  onChange={(e) => setFoodName(e.target.value)}
                  required
                />
              </div>

              <div className="form-grid">
                <div className="field">
                  <label className="field-label" htmlFor="listing-food-type">
                    Food type
                  </label>
                  <select
                    id="listing-food-type"
                    className="select"
                    value={foodType}
                    onChange={(e) => setFoodType(e.target.value)}
                  >
                    <option value="VEG">VEG</option>
                    <option value="NON_VEG">NON_VEG</option>
                  </select>
                </div>

                <div className="field">
                  <label className="field-label" htmlFor="listing-servings">
                    Servings
                  </label>
                  <input
                    id="listing-servings"
                    className="input tabular-nums"
                    type="number"
                    min={1}
                    step={1}
                    value={servings}
                    onChange={(e) => setServings(e.target.value)}
                    required
                  />
                </div>
              </div>

              <div className="field">
                <label className="field-label" htmlFor="listing-address">
                  Pickup address
                </label>
                <input
                  id="listing-address"
                  className="input"
                  type="text"
                  maxLength={500}
                  placeholder="Kitchen address and landmark"
                  value={pickupAddress}
                  onChange={(e) => setPickupAddress(e.target.value)}
                  required
                />
              </div>

              <LocationPicker
                value={location}
                onChange={setLocation}
                onAddressSuggestion={(suggested) => {
                  if (!pickupAddress.trim() || pickupAddress === autoFilledAddress) {
                    setPickupAddress(suggested);
                    setAutoFilledAddress(suggested);
                  }
                }}
                fieldLabel="Pickup pin & neighborhood"
              />

              <div className="form-grid">
                <div className="field">
                  <label className="field-label" htmlFor="listing-date">
                    Pickup date (IST)
                  </label>
                  <input
                    id="listing-date"
                    className="input tabular-nums"
                    type="date"
                    value={pickupDate}
                    onChange={(e) => setPickupDate(e.target.value)}
                    required
                  />
                </div>

                <div className="field">
                  <label className="field-label" htmlFor="listing-safe-till">
                    Safe till (IST)
                  </label>
                  <input
                    id="listing-safe-till"
                    className="input tabular-nums"
                    type="time"
                    value={safeTill}
                    onChange={(e) => setSafeTill(e.target.value)}
                    required
                  />
                </div>

                <div className="field">
                  <label className="field-label" htmlFor="listing-pickup-start">
                    Pickup start (IST)
                  </label>
                  <input
                    id="listing-pickup-start"
                    className="input tabular-nums"
                    type="time"
                    value={pickupStart}
                    onChange={(e) => setPickupStart(e.target.value)}
                    required
                  />
                </div>

                <div className="field">
                  <label className="field-label" htmlFor="listing-pickup-end">
                    Pickup end (IST)
                  </label>
                  <input
                    id="listing-pickup-end"
                    className="input tabular-nums"
                    type="time"
                    value={pickupEnd}
                    onChange={(e) => setPickupEnd(e.target.value)}
                    required
                  />
                </div>
              </div>

              <label className="field">
                Prepared at (IST, optional)
                <input
                  className="input"
                  type="datetime-local"
                  value={prepared}
                  onChange={(e) => setPrepared(e.target.value)}
                />
              </label>
              <label className="field">
                Food photo · optional, up to 5 MB
                <input
                  type="file"
                  accept="image/jpeg,image/png,image/webp"
                  disabled={processing || isSubmitting}
                  onChange={(e) => {
                    const file = e.target.files?.[0];
                    e.target.value = '';
                    if (file) void resizePhoto(file);
                  }}
                />
              </label>
              {photo && (
                <div>
                  <img width="130" src={photo} alt="Food preview" />
                  <button type="button" className="btn" onClick={() => setPhoto('')}>
                    Remove photo
                  </button>
                </div>
              )}
              {mode === 'DONATE' ? (
                <div className="field">
                  <button
                    type="button"
                    className="btn btn-primary"
                    disabled={isSubmitting || processing}
                    onClick={(e) => void handleCreateSubmit(e, true)}
                  >
                    Find nearby verified NGOs
                  </button>
                  {choices?.length === 0 && <p>No eligible NGOs nearby for this quantity and pickup time.</p>}
                  <label>
                    First donation offer
                    <select className="input" value={preferred} onChange={(e) => setPreferred(e.target.value)}>
                      <option value="">Automatic · nearest eligible NGO</option>
                      {choices?.map((c) => (
                        <option key={c.id} value={c.id}>
                          {c.name} · {c.distanceKm.toFixed(1)} km
                        </option>
                      ))}
                    </select>
                  </label>
                  <small>If declined or unanswered, the next eligible NGO can receive the offer.</small>
                </div>
              ) : (
                <div className="field">
                  <label>
                    Original price per serving (₹)
                    <input
                      className="input"
                      type="number"
                      min="2"
                      value={original}
                      onChange={(e) => setOriginal(e.target.value)}
                    />
                  </label>
                  {+original > +discountedPriceInr && +discountedPriceInr > 0 && (
                    <strong>{((1 - +discountedPriceInr / +original) * 100).toFixed(1)}% off</strong>
                  )}
                  <label>
                    <input
                      type="checkbox"
                      checked={autoDonate}
                      onChange={(e) => setAutoDonate(e.target.checked)}
                    />
                    Donate unsold servings automatically if pickup time allows
                  </label>
                </div>
              )}

              {mode === 'SELL' && (
                <div className="form-grid">
                  <div className="field">
                    <label className="field-label" htmlFor="listing-price">
                      Discount price (₹)
                    </label>
                    <input
                      id="listing-price"
                      className="input tabular-nums"
                      type="number"
                      min={1}
                      step={1}
                      value={discountedPriceInr}
                      onChange={(e) => setDiscountedPriceInr(e.target.value)}
                      required
                    />
                  </div>

                  <div className="field">
                    <label className="field-label" htmlFor="listing-sell-until">
                      Sell until (IST)
                    </label>
                    <input
                      id="listing-sell-until"
                      className="input tabular-nums"
                      type="time"
                      value={sellUntil}
                      onChange={(e) => setSellUntil(e.target.value)}
                      required
                    />
                  </div>
                </div>
              )}

              <button type="submit" className="btn btn-primary btn-full" disabled={isSubmitting || processing}>
                <Plus size={16} strokeWidth={2.2} aria-hidden="true" />
                <span>{isSubmitting ? 'Publishing...' : 'Publish Listing'}</span>
              </button>
            </form>
          </section>
        </aside>

        <section aria-label="My listings">
          <div className="dashboard-header-row" style={{ marginBottom: '16px' }}>
            <h2 className="form-panel-title">My listings</h2>
            <span className="refresh-note tabular-nums">
              {listings.length} listing{listings.length === 1 ? '' : 's'}
            </span>
          </div>

          {isLoading ? (
            <div className="dashboard-stack" aria-busy="true" aria-label="Loading provider listings">
              {[1, 2].map((idx) => (
                <div key={idx} className="card skeleton-card">
                  <div className="skeleton-line skeleton-line-lg" />
                  <div className="skeleton-line skeleton-line-sm" />
                  <div className="skeleton-line" />
                </div>
              ))}
            </div>
          ) : listings.length === 0 ? (
            <div className="card empty-state">
              <div className="empty-icon-circle" aria-hidden="true">
                <UtensilsCrossed size={24} strokeWidth={1.8} />
              </div>
              <h3 className="empty-title">No listings posted yet</h3>
              <p className="empty-subtitle">
                Create your first listing to offer a donation or sell extra portions nearby.
              </p>
            </div>
          ) : (
            <div className="dashboard-stack">
              {listings.map((listing) => {
                const isMuted = listing.status !== 'OPEN';
                const feedback = verifyFeedback[listing.id];

                return (
                  <article
                    key={listing.id}
                    className={`card dashboard-card${isMuted ? ' dashboard-card-muted' : ''}`}
                  >
                    <div className="card-top-row">
                      <div className="card-title-group">
                        <div className="card-title-line">
                          {listing.photoData && <img width="90" src={listing.photoData} alt={listing.foodName} />}
                          <h3 className="card-title">{listing.foodName}</h3>
                          <DietBadge foodType={listing.foodType} />
                          <span
                            className={`status-pill ${listing.mode === 'DONATE' ? 'status-approved' : 'status-neutral'}`}
                          >
                            {listing.mode}
                          </span>
                          <span className={listingStatusClass(listing.status)}>{listing.status}</span>
                        </div>

                        <div className="card-meta-row">
                          <span className="meta-item">
                            <MapPin size={13} strokeWidth={2} aria-hidden="true" />
                            <span>{listing.pickupAddress}</span>
                          </span>
                          <span className="meta-item tabular-nums">
                            <Clock size={13} strokeWidth={2} aria-hidden="true" />
                            <span>{formatIstPickupWindow(listing.pickupStartAt, listing.pickupEndAt)}</span>
                          </span>
                        </div>
                      </div>
                    </div>

                    <div className="kv-grid">
                      <div className="kv-item">
                        <span className="kv-label">Servings</span>
                        <span className="kv-value">
                          {listing.mode === 'SELL'
                            ? `${listing.remainingServings ?? listing.servings} / ${listing.servings} remaining`
                            : `${listing.servings} servings`}
                        </span>
                      </div>

                      {listing.mode === 'SELL' && (
                        <div className="kv-item">
                          <span className="kv-label">Discounted price</span>
                          <span className="kv-value">
                            {listing.discountedPriceInr !== null
                              ? `${formatInr(listing.discountedPriceInr)} / serving`
                              : '—'}
                          </span>
                        </div>
                      )}

                      {listing.mode === 'SELL' && (
                        <span>Auto-donation · {listing.autoDonate ? 'On' : 'Off'}</span>
                      )}
                      {listing.mode === 'SELL' && listing.sellUntil && (
                        <div className="kv-item">
                          <span className="kv-label">Sell until</span>
                          <span className="kv-value">{formatIstDateTime(listing.sellUntil)}</span>
                        </div>
                      )}

                      <div className="kv-item">
                        <span className="kv-label">Safe till</span>
                        <span className="kv-value">{formatIstDateTime(listing.safeTill)}</span>
                      </div>

                      <div className="kv-item">
                        <span className="kv-label">Created</span>
                        <span className="kv-value">{formatIstDateTime(listing.createdAt)}</span>
                      </div>
                    </div>

                    {listing.matchedNgo && (
                      <div className="handoff-ticket">
                        <div className="handoff-ticket-head">
                          <span className="handoff-heading">
                            <Building2 size={14} strokeWidth={2.2} aria-hidden="true" />
                            <span>Matched NGO Handoff</span>
                          </span>
                          <span
                            className={`status-pill ${listing.matchedNgo.offerStatus === 'COLLECTED' ? 'status-picked-up' : 'status-approved'}`}
                          >
                            {listing.matchedNgo.offerStatus}
                          </span>
                        </div>

                        <div className="handoff-ticket-body">
                          <div className="handoff-grid">
                            <div className="handoff-line">
                              <Building2 size={14} strokeWidth={2} className="handoff-line-icon" aria-hidden="true" />
                              <span>
                                <strong>{listing.matchedNgo.organizationName}</strong> ·{' '}
                                {listing.matchedNgo.contactName}
                              </span>
                            </div>
                            <div className="handoff-line">
                              <Clock size={14} strokeWidth={2} className="handoff-line-icon" aria-hidden="true" />
                              <span className="tabular-nums">
                                {formatIstPickupWindow(
                                  listing.matchedNgo.agreedPickupStartAt,
                                  listing.matchedNgo.agreedPickupEndAt,
                                )}
                              </span>
                            </div>
                            <div className="handoff-line">
                              <Mail size={14} strokeWidth={2} className="handoff-line-icon" aria-hidden="true" />
                              <span>{listing.matchedNgo.contactEmail}</span>
                            </div>
                            <div className="handoff-line">
                              <Phone size={14} strokeWidth={2} className="handoff-line-icon" aria-hidden="true" />
                              <a
                                className="tabular-nums"
                                href={`tel:${listing.matchedNgo.contactPhone.replace(/[^+0-9]/g, '')}`}
                              >
                                Call NGO · {listing.matchedNgo.contactPhone}
                              </a>
                              {listing.matchedNgo.offerStatus === 'ACCEPTED' && (
                                <a
                                  target="_blank"
                                  rel="noreferrer"
                                  href={`https://wa.me/${listing.matchedNgo.contactPhone.replace(/\D/g, '').replace(/^(\d{10})$/, '91$1')}`}
                                >
                                  WhatsApp NGO
                                </a>
                              )}
                            </div>
                            {listing.matchedNgo.collectedAt && (
                              <div className="handoff-line">
                                <CheckCircle2 size={14} strokeWidth={2} className="handoff-line-icon" aria-hidden="true" />
                                <span className="tabular-nums">
                                  <strong>Collected:</strong> {formatIstDateTime(listing.matchedNgo.collectedAt)}
                                </span>
                              </div>
                            )}
                          </div>

                          {listing.status === 'OPEN' && listing.matchedNgo.offerStatus === 'ACCEPTED' && (
                            <div className="handoff-verify-section">
                              <form
                                className="verify-row"
                                onSubmit={(e) => void handleConfirmCollection(e, listing)}
                              >
                                <label className="field-label" htmlFor={`verify-donate-code-${listing.id}`}>
                                  <KeyRound
                                    size={14}
                                    strokeWidth={2}
                                    style={{ verticalAlign: 'middle', marginRight: '6px' }}
                                    aria-hidden="true"
                                  />
                                  Verify NGO pickup code:
                                </label>
                                <input
                                  id={`verify-donate-code-${listing.id}`}
                                  className="input verify-input"
                                  type="text"
                                  maxLength={12}
                                  placeholder="A1B2C3"
                                  value={ngoCodes[listing.id] ?? ''}
                                  onChange={(e) =>
                                    setNgoCodes((prev) => ({
                                      ...prev,
                                      [listing.id]: e.target.value.toUpperCase(),
                                    }))
                                  }
                                />
                                <button
                                  type="submit"
                                  className="btn btn-primary btn-sm"
                                  disabled={completingId === listing.id}
                                >
                                  <CheckCircle2 size={15} strokeWidth={2.1} aria-hidden="true" />
                                  <span>{completingId === listing.id ? 'Verifying...' : 'Verify & Hand Over'}</span>
                                </button>
                              </form>
                            </div>
                          )}
                        </div>
                      </div>
                    )}

                    {listing.mode === 'DONATE' && !listing.matchedNgo && listing.status === 'OPEN' && (
                      <p className="privacy-hint">No confirmed NGO yet. Contact details appear after acceptance.</p>
                    )}

                    {listing.hasReservedOrders && listing.status === 'OPEN' && (
                      <div>
                        <form className="verify-row" onSubmit={(e) => void handleVerifyPickup(e, listing.id)}>
                          <label className="field-label" htmlFor={`verify-code-${listing.id}`}>
                            <KeyRound
                              size={14}
                              strokeWidth={2}
                              style={{ verticalAlign: 'middle', marginRight: '6px' }}
                              aria-hidden="true"
                            />
                            Verify customer pickup code:
                          </label>
                          <input
                            id={`verify-code-${listing.id}`}
                            className="input verify-input"
                            type="text"
                            maxLength={12}
                            placeholder="A1B2C3"
                            value={pickupCodes[listing.id] ?? ''}
                            onChange={(e) =>
                              setPickupCodes((prev) => ({
                                ...prev,
                                [listing.id]: e.target.value.toUpperCase(),
                              }))
                            }
                          />
                          <button
                            type="submit"
                            className="btn btn-primary btn-sm"
                            disabled={verifyingId === listing.id}
                          >
                            {verifyingId === listing.id ? 'Verifying...' : 'Verify'}
                          </button>
                        </form>
                      </div>
                    )}
                    {feedback && (
                      <div
                        className={`alert ${feedback.kind === 'success' ? 'alert-success' : 'alert-error'}`}
                        role={feedback.kind === 'error' ? 'alert' : 'status'}
                        style={{ marginTop: '12px' }}
                      >
                        {feedback.message}
                      </div>
                    )}
                  </article>
                );
              })}
            </div>
          )}
        </section>
      </div>
    </div>
  );
}
