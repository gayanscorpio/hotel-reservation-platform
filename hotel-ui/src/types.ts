// Shapes of the JSON the api-gateway returns. Money is always integer cents (NZD).

export type Role = 'GUEST' | 'HOTEL_MANAGER' | 'SUPPORT' | 'ADMIN';

export interface User {
  id: number | string;
  email: string;
  fullName: string;
  roles: Role[];
}

export interface AuthResponse {
  accessToken: string;
  expiresInSeconds: number;
  user: User;
}

export interface SearchParams {
  city: string;
  checkIn: string; // yyyy-MM-dd
  checkOut: string; // yyyy-MM-dd (exclusive)
  guests: number;
  rooms: number;
}

export interface RoomOffer {
  roomTypeId: number;
  name: string;
  maxGuests: number;
  roomsLeft: number;
  nightlyCents: number; // average per night
  totalCents: number; // for the whole stay, GST included
}

export interface HotelOffer {
  hotelId: number;
  name: string;
  city: string;
  address: string;
  stars: number;
  imageUrl?: string;
  amenities: string[];
  fromNightlyCents: number;
  rooms: RoomOffer[];
}

export interface RoomTypeInfo {
  id: number;
  name: string;
  description: string;
  maxGuests: number;
  bedType?: string;
}

export interface HotelInfo {
  id: number;
  name: string;
  city: string;
  address: string;
  stars: number;
  description: string;
  imageUrl?: string;
  amenities: string[];
}

export interface HotelDetail extends HotelInfo {
  roomTypes: RoomTypeInfo[];
  offers: RoomOffer[]; // present when dates are supplied
}

export type BookingStatus =
  | 'HELD'
  | 'PAYMENT_PENDING'
  | 'PAYMENT_FAILED'
  | 'CONFIRMED'
  | 'EXPIRED'
  | 'CANCELLED'
  | 'REFUND_PENDING'
  | 'REFUNDED';

export interface Booking {
  reference: string;
  status: BookingStatus;
  hotelId: number;
  hotelName: string;
  city: string;
  roomTypeId: number;
  roomTypeName: string;
  checkIn: string;
  checkOut: string;
  nights: number;
  guests: number;
  rooms: number;
  totalCents: number;
  gstCents: number;
  currency: string;
  guestName: string;
  guestEmail: string;
  canPay?: boolean;
  canCancel?: boolean;
  paymentId?: string | null;
  holdExpiresAt: string | null; // ISO UTC
  createdAt: string;
  failureCode?: string | null;
  freeCancellationUntil?: string | null;
}

export interface CreateBookingRequest {
  hotelId: number;
  roomTypeId: number;
  checkIn: string;
  checkOut: string;
  guests: number;
  rooms: number;
  guestName: string;
  guestEmail: string;
}

export interface PaymentIntent {
  paymentId: string;
  amountCents: number;
  currency: string;
  bookingReference: string;
}

export type PaymentStatus = 'CREATED' | 'PROCESSING' | 'UNKNOWN' | 'SUCCEEDED' | 'FAILED';

export interface PaymentView {
  paymentId: string;
  status: PaymentStatus;
  amountCents: number;
  currency: string;
  failureCode?: string | null;
}

export interface HistoryEntry {
  at: string;
  status: string;
  note?: string | null;
}

export interface SupportView {
  booking: Booking;
  history: HistoryEntry[];
  payment?: PaymentView | null;
  emailStatus?: string | null;
}

export interface Problem {
  status: number;
  code: string;
  message: string;
  fields: Record<string, string>;
}
