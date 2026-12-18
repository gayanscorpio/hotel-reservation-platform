import { http } from "./http";
import type {
  AuthResponse, Booking, CreateBookingRequest, HotelDetail, HotelOffer, PaymentIntent, PaymentView,
  SearchParams, SupportView, User,
} from "../types";

/** Every backend call the UI makes, typed. Paths are relative to /api (the gateway). */
export const api = {
  // ---- auth ----
  login: (email: string, password: string) =>
    http.post<AuthResponse>("/auth/login", { email, password }).then((r) => r.data),
  register: (email: string, password: string, fullName: string) =>
    http.post<User>("/auth/register", { email, password, fullName }).then((r) => r.data),
  logout: () => http.post("/auth/logout", null, { headers: { "X-Requested-With": "XMLHttpRequest" } }),

  // ---- hotels (public) ----
  cities: () => http.get<string[]>("/hotels/cities").then((r) => r.data),
  search: (p: SearchParams) => http.get<HotelOffer[]>("/hotels/search", { params: p }).then((r) => r.data),
  hotel: (id: number, p?: Omit<SearchParams, "city">) =>
    http.get<HotelDetail>(`/hotels/${id}`, { params: p }).then((r) => r.data),

  // ---- bookings (logged in) ----
  createBooking: (body: CreateBookingRequest, idempotencyKey: string) =>
    http.post<Booking>("/bookings", body, { headers: { "Idempotency-Key": idempotencyKey } }).then((r) => r.data),
  booking: (ref: string) => http.get<Booking>(`/bookings/${ref}`).then((r) => r.data),
  myBookings: () => http.get<Booking[]>("/bookings").then((r) => r.data),
  payBooking: (ref: string) => http.post<PaymentIntent>(`/bookings/${ref}/pay`).then((r) => r.data),
  cancelBooking: (ref: string) => http.post<Booking>(`/bookings/${ref}/cancel`).then((r) => r.data),

  // ---- payments ----
  confirmPayment: (paymentId: string, methodToken: string) =>
    http.post<PaymentView>(`/payments/${paymentId}/confirm`, { methodToken }).then((r) => r.data),

  // ---- support ----
  supportBooking: (ref: string) => http.get<SupportView>(`/bookings/support/${ref}`).then((r) => r.data),
};
