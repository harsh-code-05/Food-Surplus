const TOKEN_STORAGE_KEY = 'food_surplus_token';
const API_BASE_URL = (import.meta.env.VITE_API_BASE_URL || 'http://localhost:8080').replace(/\/+$/, '');

let onUnauthorized = null;

export function registerUnauthorizedHandler(listener) {
  onUnauthorized = listener;
  return () => {
    if (onUnauthorized === listener) {
      onUnauthorized = null;
    }
  };
}

export function getStoredToken() {
  try {
    return localStorage.getItem(TOKEN_STORAGE_KEY);
  } catch {
    return null;
  }
}

export function setStoredToken(token) {
  localStorage.setItem(TOKEN_STORAGE_KEY, token);
}

export function clearStoredToken() {
  try {
    localStorage.removeItem(TOKEN_STORAGE_KEY);
  } catch {
    // Ignore storage failures in restricted contexts.
  }
}

export class ApiClientError extends Error {
  constructor(status, message, fieldErrors) {
    super(message);
    this.name = 'ApiClientError';
    this.status = status;
    this.fieldErrors = fieldErrors;
  }
}

async function request(path, options = {}) {
  const { body, skipAuth = false, skipUnauthorizedReset = false, headers: customHeaders, ...rest } = options;

  const headers = new Headers(customHeaders);
  headers.set('Accept', 'application/json');
  if (body !== undefined) {
    headers.set('Content-Type', 'application/json');
  }

  if (!skipAuth) {
    const token = getStoredToken();
    if (token) {
      headers.set('Authorization', `Bearer ${token}`);
    }
  }

  const response = await fetch(`${API_BASE_URL}${path}`, {
    cache: 'no-store',
    ...rest,
    headers,
    body: body !== undefined ? JSON.stringify(body) : undefined,
  });

  const text = await response.text();
  let parsed = null;
  if (text) {
    try {
      parsed = JSON.parse(text);
    } catch {
      parsed = null;
    }
  }

  if (!response.ok) {
    if (response.status === 401 && !skipUnauthorizedReset) {
      clearStoredToken();
      onUnauthorized?.();
    }

    const errPayload = parsed;
    const fieldMessages = errPayload?.fieldErrors
      ? Object.values(errPayload.fieldErrors).filter(Boolean)
      : [];
    const message =
      fieldMessages.length > 0
        ? fieldMessages.join('. ')
        : errPayload?.message || `Request failed (${response.status})`;

    throw new ApiClientError(response.status, message, errPayload?.fieldErrors);
  }

  return parsed;
}

export const api = {
  register(payload) {
    return request('/auth/register', {
      method: 'POST',
      body: payload,
      skipAuth: true,
      skipUnauthorizedReset: true,
    });
  },

  login(email, password) {
    return request('/auth/login', {
      method: 'POST',
      body: { email, password },
      skipAuth: true,
      skipUnauthorizedReset: true,
    });
  },

  googleAuth(idToken, role) {
    const body = role ? { idToken, role } : { idToken };
    return request('/auth/google', {
      method: 'POST',
      body,
      skipAuth: true,
      skipUnauthorizedReset: true,
    });
  },

  getMe() {
    return request('/auth/me');
  },

  getNearbyListings(lat, lng, radiusKm) {
    const params = new URLSearchParams({
      lat: String(lat),
      lng: String(lng),
      radiusKm: String(radiusKm),
    });
    return request(`/listings/nearby?${params.toString()}`);
  },

  createCustomerOrder(payload) {
    return request('/customer/orders', {
      method: 'POST',
      body: payload,
    });
  },

  cancelOrder(id) {
    return request(`/customer/orders/${id}/cancel`, { method: 'POST' });
  },

  kitchen() {
    return request('/provider/profile');
  },

  saveKitchen(body) {
    return request('/provider/profile', { method: 'PUT', body });
  },

  impact() {
    return request('/admin/impact');
  },

  getCustomerOrders() {
    return request('/customer/orders');
  },

  nearbyNgos(payload) {
    return request('/provider/ngos/nearby', {
      method: 'POST',
      body: payload,
    });
  },

  createListing(payload) {
    return request('/listings', {
      method: 'POST',
      body: payload,
    });
  },

  getProviderListings() {
    return request('/provider/listings');
  },

  completeProviderListing(listingId, payload) {
    return request(`/provider/listings/${listingId}/complete`, {
      method: 'POST',
      body: payload,
    });
  },

  verifyPickupCode(listingId, payload) {
    return request(`/provider/listings/${listingId}/orders/verify-pickup`, {
      method: 'POST',
      body: payload,
    });
  },

  getNgoProfile() {
    return request('/ngo/profile');
  },

  submitNgoProfile(payload) {
    return request('/ngo/profile', {
      method: 'POST',
      body: payload,
    });
  },

  getNgoOffers() {
    return request('/ngo/offers');
  },

  acceptNgoOffer(offerId) {
    return request(`/ngo/offers/${offerId}/accept`, {
      method: 'POST',
    });
  },

  declineNgoOffer(offerId) {
    return request(`/ngo/offers/${offerId}/decline`, {
      method: 'POST',
    });
  },

  getAdminNgos(status) {
    const query = status ? `?status=${encodeURIComponent(status)}` : '';
    return request(`/admin/ngos${query}`);
  },

  reviewAdminNgo(userId, status) {
    return request(`/admin/ngos/${userId}/verification`, {
      method: 'PATCH',
      body: { status },
    });
  },
};
