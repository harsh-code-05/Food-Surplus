import { useEffect, useState } from 'react';
import { Clock, MapPin, ReceiptText, Store } from 'lucide-react';
import { Link } from 'react-router-dom';
import { api, ApiClientError } from '../api/client';
import { CopyCodeButton } from '../components/CopyCodeButton';
import type { CustomerOrderResponse, CustomerOrderStatus } from '../types/api';
import { formatInr, formatIstDateTime, formatIstPickupWindow } from '../utils/format';

function statusBadgeClass(status: CustomerOrderStatus): string {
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
  const [orders, setOrders] = useState<CustomerOrderResponse[]>([]);
  const [isLoading, setIsLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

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

  return (
    <div>
      <div className="page-header">
        <h1 className="page-title">My pickup passes</h1>
        <p className="page-subtitle">Show your 6-character code at the kitchen counter to collect your reserved meals.</p>
      </div>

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
          {orders.map((order) => (
            <article key={order.orderId} className="card pickup-pass-card">
              <div className="pickup-pass-main">
                <div className="order-title-row">
                  <h2 className="order-title">{order.foodName}</h2>
                  <span className={statusBadgeClass(order.status)}>{order.status}</span>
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
                    <span>{order.pickupAddress}</span>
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

                <div className="pickup-code-box" style={{ width: '100%' }}>
                  <span className="pickup-code-label">Pickup Code</span>
                  <span className="pickup-code-value">{order.pickupCode}</span>
                </div>

                <CopyCodeButton code={order.pickupCode} compact />
              </div>
            </article>
          ))}
        </div>
      )}
    </div>
  );
}
