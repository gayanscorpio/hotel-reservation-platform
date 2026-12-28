import { http, toAuthResponse, type AuthApiResponse } from "./http";
import type {
  AuthResponse, Booking, CreateBookingRequest, HotelDetail, HotelOffer, PaymentIntent, PaymentView,
  SearchParams, SupportView, BookingStatus
} from "../types";

// What booking-service sends (Dtos.BookingView).
interface BookingApi {
  bookingRef: string; status: BookingStatus;
  hotelId: number; hotelName: string; roomTypeName: string;
  checkIn: string; checkOut: string; nights: number; units: number; guests: number;
  totalCents: number; gstCents: number; currency: string;
  holdExpiresAt: string | null; paymentId: string | null;
  contactName: string; contactEmail: string; contactPhone: string | null;
  canPay: boolean; canCancel: boolean; freeCancellation: boolean;
  freeCancellationUntil: string | null;   // a plain date, e.g. 2027-01-08
  refundCents: number; createdAt: string;
}

const toBooking = (d: BookingApi): Booking => ({
  reference: d.bookingRef,
  status: d.status,
  hotelId: d.hotelId,
  hotelName: d.hotelName,
  city: '',                          // not in BookingView yet (see the note below)
  roomTypeId: 0,                     // not in BookingView; the UI does not use it
  roomTypeName: d.roomTypeName,
  checkIn: d.checkIn,
  checkOut: d.checkOut,
  nights: d.nights,
  guests: d.guests,
  rooms: d.units,
  totalCents: d.totalCents,
  gstCents: d.gstCents,
  currency: d.currency,
  guestName: d.contactName,
  guestEmail: d.contactEmail,
  holdExpiresAt: d.holdExpiresAt,
  createdAt: d.createdAt,
  failureCode: null,                 // not in BookingView yet (see the note below)
  freeCancellationUntil: d.freeCancellationUntil,
  canPay: d.canPay,
  canCancel: d.canCancel,
  paymentId: d.paymentId,
});

// Dtos.PaymentIntentView has no booking reference, so the caller passes it.
const toPaymentIntent = (d: { paymentId: string; amountCents: number; currency: string }, ref: string): PaymentIntent => ({
  paymentId: d.paymentId, amountCents: d.amountCents, currency: d.currency, bookingReference: ref,
});

// Dtos.SupportView: history lines call the text "reason"; the UI calls it "note".
const toSupportView = (d: { booking: BookingApi; history: { status: string; reason: string | null; at: string }[] }): SupportView => ({
  booking: toBooking(d.booking),
  history: d.history.map((h) => ({ at: h.at, status: h.status, note: h.reason })),
});

// What hotel-service really returns for /hotels/search.
interface HotelOfferApi {
  id: number; name: string; city: string; address: string; starRating: number;
  amenities: string[]; imageColor?: string; fromNightCents: number;
  rooms: {
    roomTypeId: number; name: string; maxGuests: number; freeUnits: number;
    fromNightCents: number; totalCents: number
  }[];
}

// Backend names -> the names the UI types use.
const toHotelOffer = (h: HotelOfferApi): HotelOffer => ({
  hotelId: h.id,
  name: h.name,
  city: h.city,
  address: h.address,
  stars: h.starRating,
  amenities: h.amenities ?? [],
  fromNightlyCents: h.fromNightCents,
  rooms: h.rooms.map((r) => ({
    roomTypeId: r.roomTypeId,
    name: r.name,
    maxGuests: r.maxGuests,
    roomsLeft: r.freeUnits,
    nightlyCents: r.fromNightCents,
    totalCents: r.totalCents,
  })),
});

// What hotel-service really returns for GET /hotels/{id}.
interface HotelDetailApi {
  hotel: {
    id: number; name: string; city: string; address: string; description: string;
    starRating: number; amenities: string[];
    roomTypes: { id: number; name: string; description: string; maxGuests: number; basePriceCents: number }[];
  };
  offers?: HotelOfferApi["rooms"];   // same room fields as in the search result
}

// Flatten { hotel, offers } into the single object HotelPage reads.
const toHotelDetail = (d: HotelDetailApi): HotelDetail => ({
  id: d.hotel.id,
  name: d.hotel.name,
  city: d.hotel.city,
  address: d.hotel.address,
  description: d.hotel.description,
  stars: d.hotel.starRating,
  amenities: d.hotel.amenities ?? [],
  roomTypes: (d.hotel.roomTypes ?? []).map((r) => ({
    id: r.id, name: r.name, description: r.description, maxGuests: r.maxGuests,
  })),
  offers: (d.offers ?? []).map((o) => ({
    roomTypeId: o.roomTypeId,
    name: o.name,
    maxGuests: o.maxGuests,
    roomsLeft: o.freeUnits,
    nightlyCents: o.fromNightCents,
    totalCents: o.totalCents,
  })),
});

//defined login outside the object so TypeScript doesn't complain about api referring to itself.
const login = (email: string, password: string): Promise<AuthResponse> =>
  http.post<AuthApiResponse>("/auth/login", { email, password }).then((r) => toAuthResponse(r.data));

/** Every backend call the UI makes, typed. Paths are relative to /api (the gateway). */
export const api = {
  // ---- auth ----
  login,
  register: async (email: string, password: string, fullName: string): Promise<AuthResponse> => {
    await http.post("/auth/register", { email, password, fullName });   // creates the account
    return login(email, password);                                       // then signs in
  },
  logout: () => http.post("/auth/logout", null, { headers: { "X-Requested-With": "XMLHttpRequest" } }),

  // ---- hotels (public) ----
  cities: () => http.get<string[]>("/hotels/cities").then((r) => r.data),
  search: (p: SearchParams) => http.get<HotelOfferApi[]>("/hotels/search", { params: p }).then((r) => r.data.map(toHotelOffer)),
  hotel: (id: number, p?: Partial<SearchParams>) =>
    http.get<HotelDetailApi>(`/hotels/${id}`, {
      params: p ? { checkIn: p.checkIn, checkOut: p.checkOut, guests: p.guests, rooms: p.rooms } : undefined
    })
      .then((r) => toHotelDetail(r.data)),

  // ---- bookings (logged in) ----
  createBooking: (req: CreateBookingRequest, idempotencyKey: string) =>
    http.post<BookingApi>("/bookings", { /* roomTypeId, checkIn, checkOut, units, guests, contactName, contactEmail */
      roomTypeId: req.roomTypeId,
      checkIn: req.checkIn,
      checkOut: req.checkOut,
      units: req.rooms,          // UI "rooms"      -> booking "units"
      guests: req.guests,
      contactName: req.guestName,   // UI "guestName"  -> booking "contactName"
      contactEmail: req.guestEmail, // UI "guestEmail" -> booking "contactEmail"}
    },
      { headers: { "Idempotency-Key": idempotencyKey } }
    ).then((r) => toBooking(r.data)),

  booking: (ref: string) =>
    http.get<BookingApi>(`/bookings/${encodeURIComponent(ref)}`).then((r) => toBooking(r.data)),
  myBookings: () =>
    http.get<BookingApi[]>("/bookings").then((r) => r.data.map(toBooking)),
  payBooking: (ref: string) =>
    http.post<{ paymentId: string; amountCents: number; currency: string }>(`/bookings/${encodeURIComponent(ref)}/pay`)
      .then((r) => toPaymentIntent(r.data, ref)),
  cancelBooking: (ref: string) =>
    http.post<BookingApi>(`/bookings/${encodeURIComponent(ref)}/cancel`).then((r) => toBooking(r.data)),

  // ---- payments ----
  confirmPayment: (paymentId: string, methodToken: string) =>
    http.post<PaymentView>(`/payments/${paymentId}/confirm`, { methodToken }).then((r) => r.data),

  // ---- support ----
  supportBooking: (ref: string) =>
    http.get<Parameters<typeof toSupportView>[0]>(`/bookings/support/${encodeURIComponent(ref)}`).then((r) =>
      toSupportView(r.data)),
};
