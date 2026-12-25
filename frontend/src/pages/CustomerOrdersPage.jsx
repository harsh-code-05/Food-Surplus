import { useEffect, useState } from 'react';
import { Clock, MapPin, ReceiptText, Store } from 'lucide-react';
import { Link } from 'react-router-dom';
import { api, ApiClientError } from '../api/client';
import { CopyCodeButton } from '../components/CopyCodeButton';
import { formatInr, formatIstDateTime, formatIstPickupWindow } from '../utils/format';

function statusBadgeClass(status) {
  switch (status) {
    case 'PICKED_UP':
      return 'status-pill status-picked-up';
    case 'CANCELLED':
      return 'status-pill status-cancelled';
    case 'RESERVED':
    default:
      return 'status-pill status-reserved';
  }
}

export function CustomerOrdersPage() {
  const [tab, setTab] = useState('All');
  const [pending, setPending] = useState(null);
  const [notice, setNotice] = useState('');
  const [now, setNow] = useState(Date.now);
  useEffect(() => {
    const id = window.setInterval(() => setNow(Date.now()), 5000);
    return () => window.clearInterval(id);
  }, []);
  const [orders, setOrders] = useState([]);
  const [isLoading, setIsLoading] = useState(true);
  const [error, setError] = useState(null);

  useEffect(() => {
    let active = true;
    api
      .getCustomerOrders()
      .then((data) => {
        if (active) {
          setOrders(data);
        }
      })
      .catch((err) => {
        if (active) {
          setError(err instanceof ApiClientError ? err.message : 'Unable to load your orders.');
        }
      })
      .finally(() => {
        if (active) {
          setIsLoading(false);
        }
      });

    return () => {
      active = false;
    };
  }, []);

  const active = (o) => o.status === 'RESERVED' && Date.parse(o.pickupEndAt) > now;
  const shown = orders.filter((o) => tab === 'All' || (tab === 'Upcoming' ? active(o) : !active(o)));

  async function cancel(o) {
    if (
      pending !== null ||
      !window.confirm(`Cancel ${o.servings} × ${o.foodName}? These servings will be available to other customers.`)
    ) {
      return;
    }
    setPending(o.orderId);
    setNotice('');
    setError(null);
    try {
      const updated = await api.cancelOrder(o.orderId);
      setOrders((prev) => prev.map((item) => (item.orderId === updated.orderId ? updated : item)));
      setNotice(`Order #${o.orderId} cancelled. You can find it in History.`);
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Could not cancel your order.');
      try {
        setOrders(await api.getCustomerOrders());
      } catch {
        /* Keep the cancellation error visible. */
      }
    } finally {
      setPending(null);
    }
  }

  return (
    <div>
      <div className="page-header">
        <h1 className="page-title">Your orders</h1>
        <p className="page-subtitle">Show your 6-character code at the kitchen counter to collect your reserved meals.</p>
      </div>

      <div className="switches" aria-label="Order history">
        {['All', 'Upcoming', 'History'].map((t) => (
          <button key={t} aria-pressed={t === tab} onClick={() => setTab(t)}>
            {t}
          </button>
        ))}
      </div>
      {notice && (
        <p className="alert alert-success" role="status">
          {notice}
        </p>
      )}
      {error && (
        <div className="alert alert-error" role="alert" style={{ marginBottom: '24px' }}>
          {error}
        </div>
      )}

      {isLoading ? (
        <div className="orders-list" aria-busy="true" aria-label="Loading orders">
          {[1, 2].map((idx) => (
            <div key={idx} className="card skeleton-card">
              <div className="skeleton-line skeleton-line-lg" />
              <div className="skeleton-line skeleton-line-sm" />
              <div className="skeleton-line" />
            </div>
          ))}
        </div>
      ) : orders.length === 0 ? (
        <div className="card empty-state">
          <div className="empty-icon-circle" aria-hidden="true">
            <ReceiptText size={24} strokeWidth={1.8} />
          </div>
          <h2 className="empty-title">No orders yet</h2>
          <p className="empty-subtitle">Browse nearby surplus meals to reserve your first discounted pickup pass.</p>
          <Link to="/" className="btn btn-primary">
            Browse Nearby Food
          </Link>
        </div>
      ) : (
        <div className="orders-list">
          {!shown.length && <p className="quiet">No orders in this view.</p>}
          {shown.map((order) => (
            <article key={order.orderId} className="card pickup-pass-card">
              <div className="pickup-pass-main">
                <div className="order-title-row">
                  <h2 className="order-title">{order.foodName}</h2>
                  <span className={statusBadgeClass(order.status)}>
                    {order.status === 'RESERVED' && !active(order)
                      ? 'Window closed'
                      : order.status.replace('_', ' ')}
                  </span>
                </div>

                <div className="order-details">
                  <div className="order-detail-line">
                    <Store size={14} strokeWidth={2} aria-hidden="true" />
                    <span>
                      <strong>{order.restaurantName}</strong>
                    </span>
                  </div>
                  <div className="order-detail-line">
                    <MapPin size={14} strokeWidth={2} aria-hidden="true" />
                    <a
                      className="directions"
                      target="_blank"
                      rel="noreferrer"
                      href={`https://www.google.com/maps/search/?api=1&query=${encodeURIComponent(order.pickupAddress)}`}
                    >
                      {order.pickupAddress} ↗
                    </a>
                  </div>
                  <div className="order-detail-line">
                    <Clock size={14} strokeWidth={2} aria-hidden="true" />
                    <span className="tabular-nums">
                      <strong>Pickup window:</strong> {formatIstPickupWindow(order.pickupStartAt, order.pickupEndAt)}
                    </span>
                  </div>
                  <div className="refresh-note">
                    Order #{order.orderId} · Reserved {formatIstDateTime(order.createdAt)}
                    {order.pickedUpAt ? ` · Collected ${formatIstDateTime(order.pickedUpAt)}` : ''}
                  </div>
                </div>
              </div>

              <div className="pickup-pass-stub">
                <div className="order-total-row">
                  <span className="order-total-amount">{formatInr(order.totalPriceInr)}</span>
                  <span className="order-total-label tabular-nums">
                    · {order.servings} {order.servings === 1 ? 'serving' : 'servings'}
                  </span>
                </div>

                {active(order) && (
                  <>
                    <div className="pickup-code-box" style={{ width: '100%' }}>
                      <span className="pickup-code-label">Pickup Code</span>
                      <span className="pickup-code-value">{order.pickupCode}</span>
                    </div>

                    <CopyCodeButton code={order.pickupCode} compact />
                    {order.cancelUntil && Date.parse(order.cancelUntil) > now && (
                      <>
                        <small>Cancel before {formatIstDateTime(order.cancelUntil)}</small>
                        <button
                          disabled={pending !== null}
                          className="btn btn-danger-outline btn-sm"
                          onClick={() => void cancel(order)}
                        >
                          {pending === order.orderId ? 'Cancelling…' : 'Cancel order'}
                        </button>
                      </>
                    )}
                  </>
                )}
              </div>
            </article>
          ))}
        </div>
      )}
    </div>
  );
}
