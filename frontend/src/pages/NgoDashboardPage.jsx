import { useCallback, useEffect, useRef, useState } from 'react';
import {
  BellRing,
  Building2,
  Check,
  Clock,
  HeartHandshake,
  Lock,
  Mail,
  MapPin,
  Phone,
  RefreshCw,
  ShieldAlert,
  ShieldCheck,
  Store,
  Timer,
  X,
} from 'lucide-react';
import { api, ApiClientError } from '../api/client';
import { CopyCodeButton } from '../components/CopyCodeButton';
import { DietBadge } from '../components/DietBadge';
import { LocationPicker } from '../components/LocationPicker';
import {
  getInitialLocation,
  isDefaultIndiaLocation,
  isValidLocationCoords,
} from '../constants/locations';
import { useAuth } from '../context/AuthContext';
import {
  formatApiError,
  formatCountdown,
  formatDistanceKm,
  formatIstDateTime,
  formatIstPickupWindow,
  formatLocalTimeShort,
} from '../utils/format';

function verificationStatusClass(status) {
  switch (status) {
    case 'APPROVED':
      return 'status-pill status-approved';
    case 'REJECTED':
      return 'status-pill status-rejected';
    case 'PENDING':
    default:
      return 'status-pill status-pending';
  }
}

function offerStatusClass(status) {
  switch (status) {
    case 'ACCEPTED':
      return 'status-pill status-approved';
    case 'COLLECTED':
      return 'status-pill status-picked-up';
    case 'PENDING':
      return 'status-pill status-pending';
    case 'DECLINED':
    case 'EXPIRED':
    default:
      return 'status-pill status-neutral';
  }
}

export function NgoDashboardPage() {
  const { user } = useAuth();

  const [profile, setProfile] = useState(null);
  const [hasProfile, setHasProfile] = useState(false);
  const [isLoadingProfile, setIsLoadingProfile] = useState(true);
  const [profileError, setProfileError] = useState(null);

  // Onboarding form state when GET /ngo/profile returns 404
  const [registrationNumber, setRegistrationNumber] = useState('');
  const [contactName, setContactName] = useState(user?.displayName ?? '');
  const [contactEmail, setContactEmail] = useState(user?.email ?? '');
  const [contactPhone, setContactPhone] = useState(user?.phone ?? '');
  const [address, setAddress] = useState('');
  const [autoFilledAddress, setAutoFilledAddress] = useState('');
  const [location, setLocation] = useState(() => getInitialLocation());
  const [memberCount, setMemberCount] = useState('15');
  const [maxServingsPerDonation, setMaxServingsPerDonation] = useState('60');
  const [acceptedFoodType, setAcceptedFoodType] = useState('ALL');
  const [dailyPickupStart, setDailyPickupStart] = useState('09:00');
  const [dailyPickupEnd, setDailyPickupEnd] = useState('21:00');
  const [submitProfileError, setSubmitProfileError] = useState(null);
  const [isSubmittingProfile, setIsSubmittingProfile] = useState(false);

  // Offers state
  const [offers, setOffers] = useState([]);
  const [isLoadingOffers, setIsLoadingOffers] = useState(false);
  const [offersError, setOffersError] = useState(null);
  const [offersBanner, setOffersBanner] = useState(null);
  const [actingOfferId, setActingOfferId] = useState(null);
  const [nowMs, setNowMs] = useState(() => Date.now());

  const fetchOffersRequestIdRef = useRef(0);
  const submittingProfileRef = useRef(false);
  const actingOfferRef = useRef(false);

  const loadProfile = useCallback(async () => {
    setIsLoadingProfile(true);
    setProfileError(null);
    try {
      const data = await api.getNgoProfile();
      setProfile(data);
      setHasProfile(true);
    } catch (err) {
      if (err instanceof ApiClientError && err.status === 404) {
        setProfile(null);
        setHasProfile(false);
      } else {
        setProfileError(formatApiError(err, 'Unable to load your NGO profile.'));
      }
    } finally {
      setIsLoadingProfile(false);
    }
  }, []);

  const fetchOffers = useCallback(async (silent = false) => {
    const requestId = ++fetchOffersRequestIdRef.current;
    if (!silent) {
      setIsLoadingOffers(true);
    }
    setOffersError(null);
    try {
      const data = await api.getNgoOffers();
      if (fetchOffersRequestIdRef.current === requestId) {
        setOffers(data);
        setNowMs(Date.now());
      }
    } catch (err) {
      if (fetchOffersRequestIdRef.current === requestId) {
        setOffersError(formatApiError(err, 'Unable to load donation offers.'));
      }
    } finally {
      if (!silent && fetchOffersRequestIdRef.current === requestId) {
        setIsLoadingOffers(false);
      }
    }
  }, []);

  useEffect(() => {
    void loadProfile();
  }, [loadProfile]);

  useEffect(() => {
    if (!hasProfile) return;
    void fetchOffers(false);
  }, [hasProfile, fetchOffers]);

  useEffect(() => {
    if (!hasProfile) return;
    const intervalId = window.setInterval(() => {
      if (document.visibilityState === 'visible') {
        void fetchOffers(true);
      }
    }, 15_000);
    return () => window.clearInterval(intervalId);
  }, [hasProfile, fetchOffers]);

  const hasPendingOffers = offers.some((offer) => offer.status === 'PENDING' || offer.status === 'ACCEPTED');
  useEffect(() => {
    if (!hasPendingOffers) return;
    setNowMs(Date.now());
    const timerId = window.setInterval(() => {
      setNowMs(Date.now());
    }, 1_000);
    return () => window.clearInterval(timerId);
  }, [hasPendingOffers]);

  async function handleProfileSubmit(event) {
    event.preventDefault();
    if (submittingProfileRef.current) return;
    setSubmitProfileError(null);

    const members = Number(memberCount);
    const maxServings = Number(maxServingsPerDonation);

    if (
      !registrationNumber.trim() ||
      !contactName.trim() ||
      !contactEmail.trim() ||
      !contactPhone.trim() ||
      !address.trim()
    ) {
      setSubmitProfileError('Please complete all required NGO registration and contact fields.');
      return;
    }
    if (!isValidLocationCoords(location.latitude, location.longitude) || isDefaultIndiaLocation(location)) {
      setSubmitProfileError('Please pick your organization hub location using area search, GPS, or the map pin.');
      return;
    }
    if (!Number.isInteger(members) || members <= 0 || !Number.isInteger(maxServings) || maxServings <= 0) {
      setSubmitProfileError('Member count and max servings per donation must be positive whole numbers.');
      return;
    }
    if (!dailyPickupStart || !dailyPickupEnd || dailyPickupStart >= dailyPickupEnd) {
      setSubmitProfileError('Daily pickup start time must be earlier than daily pickup end time.');
      return;
    }

    submittingProfileRef.current = true;
    setIsSubmittingProfile(true);
    try {
      const created = await api.submitNgoProfile({
        registrationNumber: registrationNumber.trim(),
        contactName: contactName.trim(),
        contactEmail: contactEmail.trim(),
        contactPhone: contactPhone.trim(),
        address: address.trim(),
        latitude: location.latitude,
        longitude: location.longitude,
        memberCount: members,
        maxServingsPerDonation: maxServings,
        acceptedFoodType,
        dailyPickupStart,
        dailyPickupEnd,
      });
      setProfile(created);
      setHasProfile(true);
      setOffersBanner('NGO profile submitted! An administrator will review your verification shortly.');
    } catch (err) {
      setSubmitProfileError(formatApiError(err, 'Unable to submit NGO profile.'));
    } finally {
      submittingProfileRef.current = false;
      setIsSubmittingProfile(false);
    }
  }

  async function handleOfferAction(offerId, action) {
    if (actingOfferRef.current) return;
    actingOfferRef.current = true;
    setActingOfferId(offerId);
    setOffersError(null);
    setOffersBanner(null);

    try {
      const updated =
        action === 'accept' ? await api.acceptNgoOffer(offerId) : await api.declineNgoOffer(offerId);
      setOffers((prev) => prev.map((item) => (item.offerId === updated.offerId ? updated : item)));
      setOffersBanner(
        action === 'accept'
          ? 'Offer accepted! Pickup address and provider contact ticket are unlocked below.'
          : 'Offer declined. The listing cascades to the next verified NGO.',
      );
      await fetchOffers(true);
    } catch (err) {
      setOffersError(formatApiError(err, `Unable to ${action} offer.`));
      await fetchOffers(true);
    } finally {
      actingOfferRef.current = false;
      setActingOfferId(null);
    }
  }

  const [section, setSection] = useState('All');
  const group = (offer) => {
    if (offer.status === 'PENDING' && Date.parse(offer.expiresAt) > nowMs) return 'New';
    if (offer.status === 'ACCEPTED' && Date.parse(offer.pickupEndAt) > nowMs) return 'Pickups';
    return 'History';
  };
  const visible = offers.filter((o) => section === 'All' || section === group(o));
  const activeOfferCount = offers.filter((o) => group(o) === 'New').length;
  const collected = offers.reduce((sum, o) => sum + (o.status === 'COLLECTED' ? o.servings : 0), 0);
  const claimedCount = offers.filter((offer) => offer.status === 'ACCEPTED' || offer.status === 'COLLECTED').length;
  const verificationLabel = isLoadingProfile
    ? '—'
    : profile
      ? profile.verificationStatus
      : 'UNSUBMITTED';

  return (
    <div>
      <div className="dashboard-header-row">
        <div className="page-header">
          <h1 className="page-title">Donation pickups</h1>
          <p className="page-subtitle">
            Track verification status, claim timed donation offers, and view unlocked pickup tickets.
          </p>
        </div>

        {hasProfile && (
          <div className="dashboard-actions">
            <button
              type="button"
              className="btn btn-secondary btn-sm"
              onClick={() => void fetchOffers(false)}
              disabled={isLoadingOffers}
            >
              <RefreshCw size={14} strokeWidth={2} aria-hidden="true" />
              <span>Refresh Offers</span>
            </button>
          </div>
        )}
      </div>

      <section className="kpi-grid" aria-label="NGO overview metrics">
        <div className="card kpi-card">
          <span
            className={`kpi-icon ${
              profile?.verificationStatus === 'APPROVED'
                ? 'kpi-icon-accent'
                : profile?.verificationStatus === 'REJECTED'
                  ? 'kpi-icon-danger'
                  : 'kpi-icon-amber'
            }`}
            aria-hidden="true"
          >
            {profile?.verificationStatus === 'APPROVED' ? (
              <ShieldCheck size={20} strokeWidth={2} />
            ) : profile?.verificationStatus === 'REJECTED' ? (
              <ShieldAlert size={20} strokeWidth={2} />
            ) : (
              <Clock size={20} strokeWidth={2} />
            )}
          </span>
          <div className="kpi-meta">
            <span className="kpi-label">Verification Status</span>
            <span className="kpi-value">{verificationLabel}</span>
          </div>
        </div>

        <div className="card kpi-card">
          <span className="kpi-icon kpi-icon-amber" aria-hidden="true">
            <BellRing size={20} strokeWidth={2} />
          </span>
          <div className="kpi-meta">
            <span className="kpi-label">Active Offers</span>
            <span className="kpi-value">{!hasProfile ? '—' : activeOfferCount}</span>
          </div>
        </div>

        <div className="card kpi-card">
          <span className="kpi-icon kpi-icon-accent" aria-hidden="true">
            <HeartHandshake size={20} strokeWidth={2} />
          </span>
          <div className="kpi-meta">
            <span className="kpi-label">Claimed</span>
            <span className="kpi-value">{!hasProfile ? '—' : claimedCount}</span>
          </div>
        </div>
      </section>

      {profileError && (
        <div className="alert alert-error" role="alert" style={{ marginBottom: '20px' }}>
          {profileError}
        </div>
      )}

      {isLoadingProfile ? (
        <div className="card skeleton-card" aria-busy="true" aria-label="Loading NGO profile">
          <div className="skeleton-line skeleton-line-lg" />
          <div className="skeleton-line skeleton-line-sm" />
          <div className="skeleton-line" />
        </div>
      ) : !hasProfile && !profileError ? (
        <section className="card form-panel" aria-label="Submit NGO profile">
          <div className="form-panel-header">
            <div>
              <h2 className="form-panel-title">Complete NGO onboarding</h2>
              <p className="page-subtitle" style={{ marginTop: '4px' }}>
                Submit your organization details for admin verification to start receiving nearby donation offers.
              </p>
            </div>
          </div>

          <form className="form-stack" onSubmit={handleProfileSubmit} noValidate>
            {submitProfileError && (
              <div className="alert alert-error" role="alert">
                {submitProfileError}
              </div>
            )}

            <div className="form-grid">
              <div className="field">
                <label className="field-label" htmlFor="ngo-reg-no">
                  Registration number
                </label>
                <input
                  id="ngo-reg-no"
                  className="input"
                  type="text"
                  maxLength={100}
                  placeholder="e.g. UP/KNP/NGO-2024-101"
                  value={registrationNumber}
                  onChange={(e) => setRegistrationNumber(e.target.value)}
                  required
                />
              </div>

              <div className="field">
                <label className="field-label" htmlFor="ngo-contact-name">
                  Coordinator name
                </label>
                <input
                  id="ngo-contact-name"
                  className="input"
                  type="text"
                  maxLength={150}
                  value={contactName}
                  onChange={(e) => setContactName(e.target.value)}
                  required
                />
              </div>

              <div className="field">
                <label className="field-label" htmlFor="ngo-contact-email">
                  Contact email
                </label>
                <input
                  id="ngo-contact-email"
                  className="input"
                  type="email"
                  maxLength={254}
                  value={contactEmail}
                  onChange={(e) => setContactEmail(e.target.value)}
                  required
                />
              </div>

              <div className="field">
                <label className="field-label" htmlFor="ngo-contact-phone">
                  Contact phone
                </label>
                <input
                  id="ngo-contact-phone"
                  className="input"
                  type="tel"
                  maxLength={30}
                  placeholder="+91 98XXXXXXXX"
                  value={contactPhone}
                  onChange={(e) => setContactPhone(e.target.value)}
                  required
                />
              </div>
            </div>

            <div className="field">
              <label className="field-label" htmlFor="ngo-address">
                Organization hub address
              </label>
              <input
                id="ngo-address"
                className="input"
                type="text"
                maxLength={500}
                placeholder="Distribution hub street address and landmark"
                value={address}
                onChange={(e) => setAddress(e.target.value)}
                required
              />
            </div>

            <LocationPicker
              value={location}
              onChange={setLocation}
              onAddressSuggestion={(suggested) => {
                if (!address.trim() || address === autoFilledAddress) {
                  setAddress(suggested);
                  setAutoFilledAddress(suggested);
                }
              }}
              fieldLabel="Hub pin & neighborhood"
            />

            <div className="form-grid-3">
              <div className="field">
                <label className="field-label" htmlFor="ngo-members">
                  Volunteer members
                </label>
                <input
                  id="ngo-members"
                  className="input tabular-nums"
                  type="number"
                  min={1}
                  step={1}
                  value={memberCount}
                  onChange={(e) => setMemberCount(e.target.value)}
                  required
                />
              </div>

              <div className="field">
                <label className="field-label" htmlFor="ngo-max-servings">
                  Max servings / donation
                </label>
                <input
                  id="ngo-max-servings"
                  className="input tabular-nums"
                  type="number"
                  min={1}
                  step={1}
                  value={maxServingsPerDonation}
                  onChange={(e) => setMaxServingsPerDonation(e.target.value)}
                  required
                />
              </div>

              <div className="field">
                <label className="field-label" htmlFor="ngo-food-type">
                  Accepted food type
                </label>
                <select
                  id="ngo-food-type"
                  className="select"
                  value={acceptedFoodType}
                  onChange={(e) => setAcceptedFoodType(e.target.value)}
                >
                  <option value="ALL">ALL (Veg &amp; Non-Veg)</option>
                  <option value="VEG">VEG only</option>
                  <option value="NON_VEG">NON_VEG</option>
                </select>
              </div>
            </div>

            <div className="form-grid">
              <div className="field">
                <label className="field-label" htmlFor="ngo-pickup-start">
                  Daily pickup start (IST)
                </label>
                <input
                  id="ngo-pickup-start"
                  className="input tabular-nums"
                  type="time"
                  value={dailyPickupStart}
                  onChange={(e) => setDailyPickupStart(e.target.value)}
                  required
                />
              </div>

              <div className="field">
                <label className="field-label" htmlFor="ngo-pickup-end">
                  Daily pickup end (IST)
                </label>
                <input
                  id="ngo-pickup-end"
                  className="input tabular-nums"
                  type="time"
                  value={dailyPickupEnd}
                  onChange={(e) => setDailyPickupEnd(e.target.value)}
                  required
                />
              </div>
            </div>

            <div>
              <button type="submit" className="btn btn-primary" disabled={isSubmittingProfile}>
                {isSubmittingProfile ? 'Submitting Profile...' : 'Submit NGO Profile'}
              </button>
            </div>
          </form>
        </section>
      ) : profile ? (
        <>
          <section className="card profile-banner" aria-label="NGO verification profile">
            <div className="card-top-row">
              <div className="card-title-group">
                <div className="card-title-line">
                  <h2 className="card-title">{user?.displayName || profile.contactName}</h2>
                  <span className={verificationStatusClass(profile.verificationStatus)}>
                    {profile.verificationStatus}
                  </span>
                </div>
                <div className="card-meta-row">
                  <span className="meta-item">
                    <Building2 size={13} strokeWidth={2} aria-hidden="true" />
                    <span>Reg No: {profile.registrationNumber}</span>
                  </span>
                  <span className="meta-item">
                    <MapPin size={13} strokeWidth={2} aria-hidden="true" />
                    <span>{profile.address}</span>
                  </span>
                </div>
              </div>
            </div>

            {profile.verificationStatus === 'PENDING' && (
              <p className="privacy-hint">
                <Clock size={14} strokeWidth={2} aria-hidden="true" />
                <span>
                  Your NGO profile is queued for admin approval. Matching donation offers appear automatically once approved.
                </span>
              </p>
            )}
            {profile.verificationStatus === 'REJECTED' && (
              <p className="privacy-hint" style={{ color: 'var(--color-danger)' }}>
                <ShieldAlert size={14} strokeWidth={2} aria-hidden="true" />
                <span>This registration was marked REJECTED and will not receive new donation offers.</span>
              </p>
            )}

            <div className="kv-grid">
              <div className="kv-item">
                <span className="kv-label">Coordinator</span>
                <span className="kv-value">{profile.contactName}</span>
              </div>
              <div className="kv-item">
                <span className="kv-label">Contact</span>
                <span className="kv-value">
                  {profile.contactEmail} · {profile.contactPhone}
                </span>
              </div>
              <div className="kv-item">
                <span className="kv-label">Capacity</span>
                <span className="kv-value">
                  {profile.memberCount} members · up to {profile.maxServingsPerDonation} servings
                </span>
              </div>
              <div className="kv-item">
                <span className="kv-label">Accepted food</span>
                <span className="kv-value">{profile.acceptedFoodType}</span>
              </div>
              <div className="kv-item">
                <span className="kv-label">Daily pickup window</span>
                <span className="kv-value">
                  {formatLocalTimeShort(profile.dailyPickupStart)} – {formatLocalTimeShort(profile.dailyPickupEnd)} IST
                </span>
              </div>
            </div>
          </section>

          <section aria-label="Donation offers">
            <div className="dashboard-header-row" style={{ marginBottom: '16px' }}>
              <h2 className="form-panel-title">Donation offers</h2>
              <span className="refresh-note">Auto-refreshes every 15s while visible</span>
            </div>

            <div className="switches">
              {['All', 'New', 'Pickups', 'History'].map((t) => (
                <button key={t} aria-pressed={section === t} onClick={() => setSection(t)}>
                  {t}
                </button>
              ))}
              <span>{collected} servings collected</span>
            </div>
            {offersBanner && (
              <div className="alert alert-success" role="status" style={{ marginBottom: '16px' }}>
                {offersBanner}
              </div>
            )}

            {offersError && (
              <div className="alert alert-error" role="alert" style={{ marginBottom: '16px' }}>
                {offersError}
              </div>
            )}

            {isLoadingOffers ? (
              <div className="dashboard-stack" aria-busy="true" aria-label="Loading donation offers">
                {[1, 2].map((idx) => (
                  <div key={idx} className="card skeleton-card">
                    <div className="skeleton-line skeleton-line-lg" />
                    <div className="skeleton-line skeleton-line-sm" />
                  </div>
                ))}
              </div>
            ) : offers.length === 0 ? (
              <div className="card empty-state">
                <div className="empty-icon-circle" aria-hidden="true">
                  <HeartHandshake size={24} strokeWidth={1.8} />
                </div>
                <h3 className="empty-title">No donation offers yet</h3>
                <p className="empty-subtitle">
                  Matching food offers from nearby verified kitchens within your capacity and pickup hours will appear here.
                </p>
              </div>
            ) : (
              <div className="dashboard-stack">
                {!visible.length && <p className="quiet">No donations in this view.</p>}
                {visible.map((offer) => {
                  const isPending = group(offer) === 'New';
                  const isAccepted = group(offer) === 'Pickups';
                  const isCollected = offer.status === 'COLLECTED';
                  const hasHandoffTicket = isAccepted || isCollected;
                  const isMuted = offer.status === 'EXPIRED' || offer.status === 'DECLINED' || isCollected;
                  const countdown = isPending ? formatCountdown(offer.expiresAt, nowMs) : null;

                  return (
                    <article
                      key={offer.offerId}
                      className={`card dashboard-card${isMuted ? ' dashboard-card-muted' : ''}`}
                    >
                      <div className="card-top-row">
                        <div className="card-title-group">
                          <div className="card-title-line">
                            <h3 className="card-title">{offer.foodName}</h3>
                            <DietBadge foodType={offer.foodType} />
                            <span className={offerStatusClass(offer.status)}>
                              {!isPending && offer.status === 'PENDING'
                                ? 'EXPIRED'
                                : !isAccepted && offer.status === 'ACCEPTED'
                                  ? 'WINDOW CLOSED'
                                  : offer.status}
                            </span>
                          </div>
                          <div className="card-meta-row">
                            <span className="meta-item tabular-nums">
                              <MapPin size={13} strokeWidth={2} aria-hidden="true" />
                              <span>{formatDistanceKm(offer.distanceKm)}</span>
                            </span>
                            <span className="tabular-nums">{offer.servings} servings</span>
                            <span className="tabular-nums">Offer #{offer.offerId}</span>
                          </div>
                        </div>

                        {countdown && (
                          <span className="countdown-pill" aria-live="off">
                            <Timer size={14} strokeWidth={2.3} aria-hidden="true" />
                            <span>
                              {countdown.isExpired ? 'Expired · refreshing' : `Expires in ${countdown.label}`}
                            </span>
                          </span>
                        )}
                      </div>

                      <div className="kv-grid">
                        <div className="kv-item">
                          <span className="kv-label">Pickup window</span>
                          <span className="kv-value">
                            {formatIstPickupWindow(offer.pickupStartAt, offer.pickupEndAt)}
                          </span>
                        </div>
                        <div className="kv-item">
                          <span className="kv-label">Safe till</span>
                          <span className="kv-value">{formatIstDateTime(offer.safeTill)}</span>
                        </div>
                        <div className="kv-item">
                          <span className="kv-label">Distance</span>
                          <span className="kv-value">{formatDistanceKm(offer.distanceKm)}</span>
                        </div>
                        <div className="kv-item">
                          <span className="kv-label">Servings</span>
                          <span className="kv-value">{offer.servings}</span>
                        </div>
                      </div>

                      {isPending && (
                        <>
                          <div className="dashboard-actions">
                            <button
                              type="button"
                              className="btn btn-primary"
                              disabled={actingOfferId === offer.offerId}
                              onClick={() => void handleOfferAction(offer.offerId, 'accept')}
                            >
                              <Check size={16} strokeWidth={2.2} aria-hidden="true" />
                              <span>{actingOfferId === offer.offerId ? 'Processing...' : 'Accept Offer'}</span>
                            </button>
                            <button
                              type="button"
                              className="btn btn-secondary"
                              disabled={actingOfferId === offer.offerId}
                              onClick={() => void handleOfferAction(offer.offerId, 'decline')}
                            >
                              <X size={16} strokeWidth={2} aria-hidden="true" />
                              <span>Decline</span>
                            </button>
                          </div>
                          <p className="privacy-hint">
                            <Lock size={13} strokeWidth={2} aria-hidden="true" />
                            <span>Exact pickup address &amp; provider contact unlock after acceptance.</span>
                          </p>
                        </>
                      )}

                      {hasHandoffTicket && (
                        <div className="handoff-ticket">
                          <div className="handoff-ticket-head">
                            <span className="handoff-heading">
                              <ShieldCheck size={14} strokeWidth={2.2} aria-hidden="true" />
                              <span>Confirmed Pickup Ticket · Offer #{offer.offerId}</span>
                            </span>
                            <span className={`status-pill ${isCollected ? 'status-picked-up' : 'status-approved'}`}>
                              {isCollected ? 'COLLECTED' : 'LOCKED TO YOU'}
                            </span>
                          </div>

                          {isAccepted && offer.pickupAddress && (
                            <a
                              className="directions"
                              target="_blank"
                              rel="noreferrer"
                              href={`https://www.google.com/maps/search/?api=1&query=${encodeURIComponent(offer.pickupAddress)}`}
                            >
                              Get directions ↗
                            </a>
                          )}
                          <div className="handoff-ticket-body">
                            <div className="handoff-grid">
                              <div className="handoff-line">
                                <MapPin size={15} strokeWidth={2} className="handoff-line-icon" aria-hidden="true" />
                                <span>
                                  <strong>Address:</strong> {offer.pickupAddress ?? 'See pickup coordinates'}
                                </span>
                              </div>
                              <div className="handoff-line">
                                <Clock size={15} strokeWidth={2} className="handoff-line-icon" aria-hidden="true" />
                                <span className="tabular-nums">
                                  <strong>Agreed pickup:</strong>{' '}
                                  {offer.agreedPickupStartAt && offer.agreedPickupEndAt
                                    ? formatIstPickupWindow(offer.agreedPickupStartAt, offer.agreedPickupEndAt)
                                    : formatIstPickupWindow(offer.pickupStartAt, offer.pickupEndAt)}
                                </span>
                              </div>
                              {offer.providerContact && (
                                <>
                                  <div className="handoff-line">
                                    <Store size={15} strokeWidth={2} className="handoff-line-icon" aria-hidden="true" />
                                    <span>
                                      <strong>Kitchen:</strong> {offer.providerContact.displayName}
                                    </span>
                                  </div>
                                  <div className="handoff-line">
                                    <Mail size={15} strokeWidth={2} className="handoff-line-icon" aria-hidden="true" />
                                    <span>{offer.providerContact.email}</span>
                                  </div>
                                  {offer.providerContact.phone && (
                                    <div className="handoff-line">
                                      <Phone size={15} strokeWidth={2} className="handoff-line-icon" aria-hidden="true" />
                                      <a
                                        className="directions"
                                        href={`tel:${offer.providerContact.phone.replace(/[^+0-9]/g, '')}`}
                                      >
                                        Call {offer.providerContact.phone}
                                      </a>
                                    </div>
                                  )}
                                </>
                              )}
                              {offer.collectedAt && (
                                <div className="handoff-line">
                                  <Check size={15} strokeWidth={2} className="handoff-line-icon" aria-hidden="true" />
                                  <span className="tabular-nums">
                                    <strong>Collected:</strong> {formatIstDateTime(offer.collectedAt)}
                                  </span>
                                </div>
                              )}
                            </div>

                            {isAccepted && offer.pickupCode && (
                              <div className="ngo-pickup-stub">
                                <div className="pickup-code-box" style={{ width: '100%' }}>
                                  <span className="pickup-code-label">Pickup Code</span>
                                  <span className="pickup-code-value">{offer.pickupCode}</span>
                                </div>
                                <CopyCodeButton code={offer.pickupCode} compact />
                                <p className="ngo-pickup-hint">
                                  Show this 6-character code at the kitchen counter to collect the donation.
                                </p>
                              </div>
                            )}
                          </div>
                        </div>
                      )}

                      {isMuted && !hasHandoffTicket && (
                        <p className="privacy-hint">
                          <Lock size={13} strokeWidth={2} aria-hidden="true" />
                          <span>
                            Exact pickup address and provider contact remain private for {offer.status.toLowerCase()} offers.
                          </span>
                        </p>
                      )}
                    </article>
                  );
                })}
              </div>
            )}
          </section>
        </>
      ) : null}
    </div>
  );
}
