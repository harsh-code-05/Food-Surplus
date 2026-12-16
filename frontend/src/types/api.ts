export type UserRole = 'CUSTOMER' | 'PROVIDER' | 'NGO' | 'ADMIN';
export type PublicRegisterRole = 'CUSTOMER' | 'PROVIDER' | 'NGO';
export type FoodType = 'VEG' | 'NON_VEG';
export type ListingMode = 'DONATE' | 'SELL';
export type ListingStatus = 'OPEN' | 'COMPLETED' | 'CANCELLED' | 'EXPIRED';
export type OfferStatus = 'PENDING' | 'ACCEPTED' | 'DECLINED' | 'EXPIRED' | 'COLLECTED';
export type VerificationStatus = 'PENDING' | 'APPROVED' | 'REJECTED';
export type CustomerOrderStatus = 'RESERVED' | 'PICKED_UP' | 'CANCELLED';

export interface UserResponse {
  id: number;
  email: string;
  displayName: string;
  phone: string | null;
  role: UserRole;
}

export interface LoginResponse {
  accessToken: string;
  tokenType: string;
  expiresIn: number;
  user: UserResponse;
}

export interface RegisterRequest {
  email: string;
  password: string;
  displayName: string;
  phone?: string;
  role: PublicRegisterRole;
}

export interface GoogleAuthRequest {
  idToken: string;
  role?: PublicRegisterRole;
}

export interface NearbyListingResponse {
  originalPriceInr: number | null;
  preparedAt: string | null;
  photoData: string | null;
  safeTill: string;
  listingId: number;
  restaurantName: string;
  foodName: string;
  foodType: FoodType;
  discountedPriceInr: number;
  remainingServings: number;
  distanceKm: number;
  pickupStartAt: string;
  pickupEndAt: string;
  sellUntil: string;
}

export interface CreateListingRequest {
  preparedAt?: string;
  originalPriceInr?: number;
  photoData?: string;
  autoDonate?: boolean;
  preferredNgoId?: number;
  foodName: string;
  servings: number;
  foodType: FoodType;
  pickupAddress: string;
  pickupLatitude: number;
  pickupLongitude: number;
  pickupStartAt: string;
  pickupEndAt: string;
  safeTill: string;
  mode: ListingMode;
  discountedPriceInr?: number;
  sellUntil?: string;
}

export interface MatchedNgoSummary {
  ngoId: number;
  organizationName: string;
  contactName: string;
  contactEmail: string;
  contactPhone: string;
  offerStatus: OfferStatus;
  agreedPickupStartAt: string;
  agreedPickupEndAt: string;
  collectedAt: string | null;
}

export interface ListingResponse {
  originalPriceInr: number | null;
  preparedAt: string | null;
  photoData: string | null;
  autoDonate: boolean;
  id: number;
  providerId: number;
  foodName: string;
  servings: number;
  foodType: FoodType;
  pickupAddress: string;
  pickupLatitude: number;
  pickupLongitude: number;
  pickupStartAt: string;
  pickupEndAt: string;
  safeTill: string;
  mode: ListingMode;
  status: ListingStatus;
  createdAt: string;
  discountedPriceInr: number | null;
  remainingServings: number | null;
  sellUntil: string | null;
  hasReservedOrders: boolean;
  matchedNgo: MatchedNgoSummary | null;
}

export interface CreateCustomerOrderRequest {
  listingId: number;
  servings: number;
}

export interface VerifyPickupRequest {
  pickupCode: string;
}

export interface CustomerOrderResponse {
  orderId: number;
  listingId: number;
  foodName: string;
  restaurantName: string;
  servings: number;
  totalPriceInr: number;
  pickupCode: string;
  status: CustomerOrderStatus;
  pickupAddress: string;
  pickupStartAt: string;
  pickupEndAt: string;
  createdAt: string;
  pickedUpAt: string | null;
}

export interface SubmitNgoProfileRequest {
  registrationNumber: string;
  contactName: string;
  contactEmail: string;
  contactPhone: string;
  address: string;
  latitude: number;
  longitude: number;
  memberCount: number;
  maxServingsPerDonation: number;
  acceptedFoodType: string;
  dailyPickupStart: string;
  dailyPickupEnd: string;
}

export interface NgoProfileResponse {
  userId: number;
  registrationNumber: string;
  contactName: string;
  contactEmail: string;
  contactPhone: string;
  address: string;
  latitude: number;
  longitude: number;
  memberCount: number;
  maxServingsPerDonation: number;
  acceptedFoodType: string;
  dailyPickupStart: string;
  dailyPickupEnd: string;
  verificationStatus: VerificationStatus;
  reviewedBy: number | null;
  reviewedAt: string | null;
}

export interface ProviderContactSummary {
  displayName: string;
  email: string;
  phone: string | null;
}

export interface NgoOfferResponse {
  offerId: number;
  listingId: number;
  status: OfferStatus;
  expiresAt: string;
  distanceKm: number;
  foodName: string;
  foodType: FoodType;
  servings: number;
  pickupStartAt: string;
  pickupEndAt: string;
  safeTill: string;
  pickupAddress: string | null;
  agreedPickupStartAt: string | null;
  agreedPickupEndAt: string | null;
  providerContact: ProviderContactSummary | null;
  pickupCode: string | null;
  collectedAt: string | null;
}

export interface ApiErrorResponse {
  status: number;
  error: string;
  message: string;
  fieldErrors?: Record<string, string>;
  timestamp?: string;
}
