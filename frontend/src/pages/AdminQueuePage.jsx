import { useCallback, useEffect, useRef, useState } from 'react';
import {
  Building2,
  CheckCircle2,
  Clock,
  Mail,
  MapPin,
  Phone,
  RefreshCw,
  ShieldCheck,
  XCircle,
} from 'lucide-react';
import { api, ApiClientError } from '../api/client';
import { formatApiError, formatIstDateTime, formatLocalTimeShort } from '../utils/format';

const STATUS_TABS = ['PENDING', 'APPROVED', 'REJECTED'];

function statusBadgeClass(status) {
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

export function AdminQueuePage() {
  const [term, setTerm] = useState('');
  const [impact, setImpact] = useState(null);
  const [impactError, setImpactError] = useState(null);
  const [statusFilter, setStatusFilter] = useState('PENDING');
  const [ngos, setNgos] = useState([]);
  const [counts, setCounts] = useState({
    PENDING: 0,
    APPROVED: 0,
    REJECTED: 0,
  });
  const [countsReady, setCountsReady] = useState(false);
  const [isLoading, setIsLoading] = useState(true);
  const [error, setError] = useState(null);
  const [banner, setBanner] = useState(null);
  const [reviewingUserId, setReviewingUserId] = useState(null);
  const fetchQueueRequestIdRef = useRef(0);
  const reviewingRef = useRef(false);

  const fetchQueue = useCallback(async (targetStatus) => {
    const requestId = ++fetchQueueRequestIdRef.current;
    setIsLoading(true);
    setError(null);
    setImpactError(null);
    try {
      const [allProfiles, totalsResult] = await Promise.all([
        api.getAdminNgos(),
        api.impact().then(
          (value) => ({ ok: true, value }),
          (reason) => ({ ok: false, reason }),
        ),
      ]);
      if (fetchQueueRequestIdRef.current !== requestId) return;
      setNgos(allProfiles.filter((n) => n.verificationStatus === targetStatus));
      if (totalsResult.ok) {
        setImpact(totalsResult.value);
        setImpactError(null);
      } else {
        setImpact(null);
        setImpactError(formatApiError(totalsResult.reason, 'Unable to load platform impact summary.'));
      }
      const nextCounts = {
        PENDING: 0,
        APPROVED: 0,
        REJECTED: 0,
      };
      for (const item of allProfiles) {
        nextCounts[item.verificationStatus] += 1;
      }
      setCounts(nextCounts);
      setCountsReady(true);
    } catch (err) {
      if (fetchQueueRequestIdRef.current === requestId) {
        setError(formatApiError(err, 'Unable to load NGO verification queue.'));
      }
    } finally {
      if (fetchQueueRequestIdRef.current === requestId) {
        setIsLoading(false);
      }
    }
  }, []);

  useEffect(() => {
    void fetchQueue(statusFilter);
  }, [statusFilter, fetchQueue]);

  async function handleReview(profile, decision) {
    if (reviewingRef.current) return;
    if (
      !window.confirm(
        `${decision === 'APPROVED' ? 'Approve' : 'Reject'} registration ${profile.registrationNumber} for ${profile.contactName}?`,
      )
    ) {
      return;
    }
    reviewingRef.current = true;
    setError(null);
    setBanner(null);
    setReviewingUserId(profile.userId);
    try {
      await api.reviewAdminNgo(profile.userId, decision);
      setBanner(
        `NGO ${profile.contactName} (#${profile.registrationNumber}) has been ${decision.toLowerCase()}.`,
      );
      await fetchQueue(statusFilter);
    } catch (err) {
      setError(formatApiError(err, `Unable to mark NGO as ${decision}.`));
      if (err instanceof ApiClientError && err.status === 409) {
        await fetchQueue(statusFilter);
      }
    } finally {
      reviewingRef.current = false;
      setReviewingUserId(null);
    }
  }

  const results = ngos.filter((n) =>
    [n.contactName, n.contactEmail, n.registrationNumber, n.address, n.contactPhone].some((value) =>
      value.toLowerCase().includes(term.trim().toLowerCase()),
    ),
  );
  return (
    <div>
      <div className="dashboard-header-row">
        <div className="page-header">
          <h1 className="page-title">NGO verification</h1>
          <p className="page-subtitle">
            Review NGO registrations, verify pickup hours and capacity, and approve organizations into dispatch.
          </p>
        </div>

        <div className="dashboard-actions">
          <div className="filter-tabs" role="tablist" aria-label="Filter NGOs by verification status">
            {STATUS_TABS.map((status) => (
              <button
                key={status}
                type="button"
                role="tab"
                aria-selected={statusFilter === status}
                className={`pill${statusFilter === status ? ' pill-active' : ''}`}
                onClick={() => {
                  setBanner(null);
                  setStatusFilter(status);
                }}
              >
                {status}
              </button>
            ))}
          </div>

          <button
            type="button"
            className="btn btn-secondary btn-sm"
            onClick={() => void fetchQueue(statusFilter)}
            disabled={isLoading}
          >
            <RefreshCw size={14} strokeWidth={2} aria-hidden="true" />
            <span>Refresh</span>
          </button>
        </div>
      </div>

      <section className="kpi-grid" aria-label="Verification queue totals">
        <div className="card kpi-card">
          <span className="kpi-icon kpi-icon-amber" aria-hidden="true">
            <Clock size={20} strokeWidth={2} />
          </span>
          <div className="kpi-meta">
            <span className="kpi-label">Pending</span>
            <span className="kpi-value">{countsReady ? counts.PENDING : '—'}</span>
          </div>
        </div>

        <div className="card kpi-card">
          <span className="kpi-icon kpi-icon-accent" aria-hidden="true">
            <CheckCircle2 size={20} strokeWidth={2} />
          </span>
          <div className="kpi-meta">
            <span className="kpi-label">Approved</span>
            <span className="kpi-value">{countsReady ? counts.APPROVED : '—'}</span>
          </div>
        </div>

        <div className="card kpi-card">
          <span className="kpi-icon kpi-icon-danger" aria-hidden="true">
            <XCircle size={20} strokeWidth={2} />
          </span>
          <div className="kpi-meta">
            <span className="kpi-label">Rejected</span>
            <span className="kpi-value">{countsReady ? counts.REJECTED : '—'}</span>
          </div>
        </div>
      </section>

      {banner && (
        <div className="alert alert-success" role="status" style={{ marginBottom: '20px' }}>
          {banner}
        </div>
      )}

      {error && (
        <div className="alert alert-error" role="alert" style={{ marginBottom: '20px' }}>
          {error}
        </div>
      )}

      {impactError && (
        <div className="alert alert-error" role="alert" style={{ marginBottom: '20px' }}>
          {impactError}
        </div>
      )}

      {impact && (
        <div className="impact">
          <span>
            <b>{impact.kitchens}</b> registered kitchens
          </span>
          <span>
            <b>{impact.sold}</b> servings sold &amp; collected
          </span>
          <span>
            <b>{impact.donated}</b> servings donated &amp; collected
          </span>
        </div>
      )}
      <label className="queue-search">
        Search registrations
        <input
          type="search"
          className="input"
          value={term}
          onChange={(e) => setTerm(e.target.value)}
          placeholder="Contact, address or registration number"
        />
      </label>
      {isLoading ? (
        <div className="dashboard-stack" aria-busy="true" aria-label="Loading NGO profiles">
          {[1, 2].map((idx) => (
            <div key={idx} className="card skeleton-card">
              <div className="skeleton-line skeleton-line-lg" />
              <div className="skeleton-line skeleton-line-sm" />
              <div className="skeleton-line" />
            </div>
          ))}
        </div>
      ) : ngos.length === 0 ? (
        <div className="card empty-state">
          <div className="empty-icon-circle" aria-hidden="true">
            <ShieldCheck size={24} strokeWidth={1.8} />
          </div>
          <h2 className="empty-title">No {statusFilter.toLowerCase()} NGO profiles</h2>
          <p className="empty-subtitle">
            {statusFilter === 'PENDING'
              ? 'All submitted NGO registrations have been reviewed.'
              : `No NGOs currently have ${statusFilter} verification status.`}
          </p>
        </div>
      ) : (
        <div className="dashboard-stack">
          {!results.length && <p className="quiet">No matching registration. Try another name or number.</p>}
          {results.map((profile) => (
            <article key={profile.userId} className="card dashboard-card">
              <div className="card-top-row">
                <div className="card-title-group">
                  <div className="card-title-line">
                    <h2 className="card-title">{profile.contactName}</h2>
                    <span className={statusBadgeClass(profile.verificationStatus)}>
                      {profile.verificationStatus}
                    </span>
                    <span className="status-pill status-neutral">User #{profile.userId}</span>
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

                {profile.verificationStatus === 'PENDING' && (
                  <div className="dashboard-actions">
                    <button
                      type="button"
                      className="btn btn-primary btn-sm"
                      disabled={reviewingUserId === profile.userId}
                      onClick={() => void handleReview(profile, 'APPROVED')}
                    >
                      <CheckCircle2 size={15} strokeWidth={2.1} aria-hidden="true" />
                      <span>{reviewingUserId === profile.userId ? 'Saving...' : 'Approve'}</span>
                    </button>
                    <button
                      type="button"
                      className="btn btn-danger-outline btn-sm"
                      disabled={reviewingUserId === profile.userId}
                      onClick={() => void handleReview(profile, 'REJECTED')}
                    >
                      <XCircle size={15} strokeWidth={2} aria-hidden="true" />
                      <span>Reject</span>
                    </button>
                  </div>
                )}
              </div>

              <div className="kv-grid">
                <div className="kv-item">
                  <span className="kv-label">Email</span>
                  <span className="kv-value">
                    <Mail
                      size={13}
                      strokeWidth={2}
                      style={{ verticalAlign: 'middle', marginRight: '5px' }}
                      aria-hidden="true"
                    />
                    {profile.contactEmail}
                  </span>
                </div>
                <div className="kv-item">
                  <span className="kv-label">Phone</span>
                  <span className="kv-value">
                    <Phone
                      size={13}
                      strokeWidth={2}
                      style={{ verticalAlign: 'middle', marginRight: '5px' }}
                      aria-hidden="true"
                    />
                    {profile.contactPhone}
                  </span>
                </div>
                <div className="kv-item">
                  <span className="kv-label">Coordinates</span>
                  <span className="kv-value">
                    {profile.latitude.toFixed(4)}, {profile.longitude.toFixed(4)}
                  </span>
                </div>
                <div className="kv-item">
                  <span className="kv-label">Volunteer members</span>
                  <span className="kv-value">{profile.memberCount}</span>
                </div>
                <div className="kv-item">
                  <span className="kv-label">Max servings / donation</span>
                  <span className="kv-value">{profile.maxServingsPerDonation}</span>
                </div>
                <div className="kv-item">
                  <span className="kv-label">Accepted food type</span>
                  <span className="kv-value">{profile.acceptedFoodType}</span>
                </div>
                <div className="kv-item">
                  <span className="kv-label">Daily pickup window</span>
                  <span className="kv-value">
                    {formatLocalTimeShort(profile.dailyPickupStart)} – {formatLocalTimeShort(profile.dailyPickupEnd)} IST
                  </span>
                </div>
                {profile.reviewedAt && (
                  <div className="kv-item">
                    <span className="kv-label">Reviewed at</span>
                    <span className="kv-value">{formatIstDateTime(profile.reviewedAt)}</span>
                  </div>
                )}
              </div>
            </article>
          ))}
        </div>
      )}
    </div>
  );
}
