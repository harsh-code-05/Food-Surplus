import type {
  ApiErrorResponse,
  CreateCustomerOrderRequest,
  CreateListingRequest,
  CustomerOrderResponse,
  GoogleAuthRequest,
  ListingResponse,
  LoginResponse,
  NearbyListingResponse,
  NgoOfferResponse,
  NgoProfileResponse,
  PublicRegisterRole,
  RegisterRequest,
  SubmitNgoProfileRequest,
  UserResponse,
  VerificationStatus,
  VerifyPickupRequest,
} from '../types/api';

const TOKEN_STORAGE_KEY = 'food_surplus_token';
const API_BASE_URL = (import.meta.env.VITE_API_BASE_URL || 'http://localhost:8080').replace(/\/+$/, '');

type UnauthorizedListener = () => void;
let onUnauthorized: UnauthorizedListener | null = null;

export function registerUnauthorizedHandler(listener: UnauthorizedListener): () => void {
  onUnauthorized = listener;
  return () => {
    if (onUnauthorized === listener) {
      onUnauthorized = null;
    }
  };
}

export function getStoredToken(): string | null {
  try {
    return localStorage.getItem(TOKEN_STORAGE_KEY);
  } catch {
    return null;
  }
}

export function setStoredToken(token: string): void {
  localStorage.setItem(TOKEN_STORAGE_KEY, token);
}

export function clearStoredToken(): void {
  try {
    localStorage.removeItem(TOKEN_STORAGE_KEY);
  } catch {
    // Ignore storage failures in restricted contexts.
  }
}

export class ApiClientError extends Error {
  readonly status: number;
  readonly fieldErrors?: Record<string, string>;

  constructor(status: number, message: string, fieldErrors?: Record<string, string>) {
    super(message);
    this.name = 'ApiClientError';
    this.status = status;
    this.fieldErrors = fieldErrors;
  }
}

interface RequestOptions extends Omit<RequestInit, 'body'> {
  body?: unknown;
  skipAuth?: boolean;
  skipUnauthorizedReset?: boolean;
}

async function request<T>(path: string, options: RequestOptions = {}): Promise<T> {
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
  let parsed: unknown = null;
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

    const errPayload = parsed as ApiErrorResponse | null;
    const fieldMessages = errPayload?.fieldErrors
      ? Object.values(errPayload.fieldErrors).filter(Boolean)
      : [];
    const message =
      fieldMessages.length > 0
        ? fieldMessages.join('. ')
        : errPayload?.message || `Request failed (${response.status})`;

    throw new ApiClientError(response.status, message, errPayload?.fieldErrors);
  }

  return parsed as T;
}

export const api = {
  register(payload: RegisterRequest): Promise<UserResponse> {
    return request<UserResponse>('/auth/register', {
      method: 'POST',
      body: payload,
      skipAuth: true,
      skipUnauthorizedReset: true,
    });
  },

  login(email: string, password: string): Promise<LoginResponse> {
    return request<LoginResponse>('/auth/login', {
      method: 'POST',
      body: { email, password },
      skipAuth: true,
      skipUnauthorizedReset: true,
    });
  },

  googleAuth(idToken: string, role?: PublicRegisterRole): Promise<LoginResponse> {
    const body: GoogleAuthRequest = role ? { idToken, role } : { idToken };
    return request<LoginResponse>('/auth/google', {
      method: 'POST',
      body,
      skipAuth: true,
      skipUnauthorizedReset: true,
    });
  },

  getMe(): Promise<UserResponse> {
    return request<UserResponse>('/auth/me');
  },

  getNearbyListings(lat: number, lng: number, radiusKm: number): Promise<NearbyListingResponse[]> {
    const params = new URLSearchParams({
      lat: String(lat),
      lng: String(lng),
      radiusKm: String(radiusKm),
    });
    return request<NearbyListingResponse[]>(`/listings/nearby?${params.toString()}`);
  },

  createCustomerOrder(payload: CreateCustomerOrderRequest): Promise<CustomerOrderResponse> {
    return request<CustomerOrderResponse>('/customer/orders', {
      method: 'POST',
      body: payload,
    });
  },

  getCustomerOrders(): Promise<CustomerOrderResponse[]> {
    return request<CustomerOrderResponse[]>('/customer/orders');
  },

  nearbyNgos(payload: CreateListingRequest) {
    return request<Array<{id: number; name: string; distanceKm: number}>>('/provider/ngos/nearby', {
      method: 'POST', body: payload,
    });
  },

  createListing(payload: CreateListingRequest): Promise<ListingResponse> {
    return request<ListingResponse>('/listings', {
      method: 'POST',
      body: payload,
    });
  },

  getProviderListings(): Promise<ListingResponse[]> {
    return request<ListingResponse[]>('/provider/listings');
  },

  completeProviderListing(listingId: number, payload: VerifyPickupRequest): Promise<ListingResponse> {
    return request<ListingResponse>(`/provider/listings/${listingId}/complete`, {
      method: 'POST',
      body: payload,
    });
  },

  verifyPickupCode(listingId: number, payload: VerifyPickupRequest): Promise<CustomerOrderResponse> {
    return request<CustomerOrderResponse>(`/provider/listings/${listingId}/orders/verify-pickup`, {
      method: 'POST',
      body: payload,
    });
  },

  getNgoProfile(): Promise<NgoProfileResponse> {
    return request<NgoProfileResponse>('/ngo/profile');
  },

  submitNgoProfile(payload: SubmitNgoProfileRequest): Promise<NgoProfileResponse> {
    return request<NgoProfileResponse>('/ngo/profile', {
      method: 'POST',
      body: payload,
    });
  },

  getNgoOffers(): Promise<NgoOfferResponse[]> {
    return request<NgoOfferResponse[]>('/ngo/offers');
  },

  acceptNgoOffer(offerId: number): Promise<NgoOfferResponse> {
    return request<NgoOfferResponse>(`/ngo/offers/${offerId}/accept`, {
      method: 'POST',
    });
  },

  declineNgoOffer(offerId: number): Promise<NgoOfferResponse> {
    return request<NgoOfferResponse>(`/ngo/offers/${offerId}/decline`, {
      method: 'POST',
    });
  },

  getAdminNgos(status?: VerificationStatus): Promise<NgoProfileResponse[]> {
    const query = status ? `?status=${encodeURIComponent(status)}` : '';
    return request<NgoProfileResponse[]>(`/admin/ngos${query}`);
  },

  reviewAdminNgo(userId: number, status: 'APPROVED' | 'REJECTED'): Promise<NgoProfileResponse> {
    return request<NgoProfileResponse>(`/admin/ngos/${userId}/verification`, {
      method: 'PATCH',
      body: { status },
    });
  },
};
