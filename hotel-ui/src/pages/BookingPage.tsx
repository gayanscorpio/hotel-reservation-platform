import { useEffect, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Link, useParams } from 'react-router-dom';
import { api } from '../api/api';
import { toProblem } from '../api/http';
import ConfirmDialog from '../components/ConfirmDialog';
import Countdown from '../components/Countdown';
import Spinner from '../components/Spinner';
import StatusBadge from '../components/StatusBadge';
import { formatDate, formatDateTime, money, plural } from '../lib/format';
import type { Booking } from '../types';

/*
 *  1. The pay form and the hold timer now follow the booking STATUS from the server, so they disappear as soon as
 *     the booking is CONFIRMED, EXPIRED, CANCELLED or REFUNDED. No more running timer or clickable Pay button.
 *  2. After "Pay" the booking is reloaded, so the timer shows the extended hold (15 min) and the status is in sync.
 *  3. After "Confirm payment" the form is hidden at once (also when the answer was lost), so the guest cannot
 *     click again while the result travels through Kafka.
 *  4. After a failed attempt the old payment id is dropped: the guest presses Pay again and gets a NEW attempt.
 *  5. The card step survives a page reload (the payment id comes from the booking).
 *  6. The server's own canPay / canCancel flags are used. The EXPIRED text also covers "payment failed 3 times".
 *  7. Small fixes: two more test cards, no empty city line, free-cancellation date shown as a date.
 */

// Test cards understood by the simulated payment provider (dev only).
const TEST_METHODS = [
  { token: 'tok_success', label: 'Visa ending 4242 (succeeds)' },
  { token: 'tok_declined', label: 'Card that is declined' },
  // NEW: the other two failure cards, so every message in FAILURE_TEXT below can be tested.
  { token: 'tok_insufficient', label: 'Card with insufficient funds' },
  { token: 'tok_expired', label: 'Card that has expired' },
  { token: 'tok_timeout', label: 'Provider times out (outcome unknown)' },
];

const FAILURE_TEXT: Record<string, string> = {
  CARD_DECLINED: 'Your card was declined. Please try a different card.',
  INSUFFICIENT_FUNDS: 'There are not enough funds on that card.',
  EXPIRED_CARD: 'That card has expired.',
  PROVIDER_ERROR: 'The payment provider had a problem. You have not been charged. Please try again.',
};

const POLL_MS = 1500;
const SLOW_AFTER_MS = 90_000;

export default function BookingPage() {
  const { ref = '' } = useParams();
  const qc = useQueryClient();

  const [paymentId, setPaymentId] = useState<string | null>(null);
  const [method, setMethod] = useState(TEST_METHODS[0].token);
  const [error, setError] = useState<string | null>(null);
  const [askCancel, setAskCancel] = useState(false);
  const [pendingSince, setPendingSince] = useState<number | null>(null);
  const [now, setNow] = useState(Date.now());
  // true after a confirm call whose answer never arrived (network error or 5xx). The payment may still go
  // through, so we hide the Confirm button instead of inviting a second click. The page keeps polling for the result.
  const [outcomeUnknown, setOutcomeUnknown] = useState(false);

  const q = useQuery({
    queryKey: ['booking', ref],
    queryFn: () => api.booking(ref),
    // While the payment is being processed the saga finishes asynchronously over Kafka, so poll.
    // Polling stops by itself once the status is anything other than PAYMENT_PENDING (CONFIRMED, EXPIRED, ...).
    refetchInterval: (query) => (query.state.data?.status === 'PAYMENT_PENDING' ? POLL_MS : false),
  });
  const b = q.data;

  const refresh = (nb: Booking) => qc.setQueryData(['booking', ref], nb);

  // The payment this page is working with.
  // the id from this session wins; after a reload it comes from the booking, but ONLY while the booking
  // is PAYMENT_PENDING. In PAYMENT_FAILED the stored id belongs to a dead payment and must not be reused.
  const status = b?.status;
  const pid = paymentId ?? (status === 'PAYMENT_PENDING' ? b?.paymentId ?? null : null);

  const confirm = useMutation({
    mutationFn: () => api.confirmPayment(pid as string, method),
    onSuccess: () => { setError(null); void q.refetch(); },
    onError: (e) => {
      // A timeout here does NOT mean the payment failed: the saga will resolve it. Just keep polling.
      const p = toProblem(e);
      const unknown = p.status === 0 || p.status >= 500;
      setOutcomeUnknown(unknown);   // NEW: no second click while the first outcome is unknown
      setError(unknown ? 'We have not heard back yet. Checking your payment…' : p.message);
      void q.refetch();
    },
  });

  const pay = useMutation({
    mutationFn: () => api.payBooking(ref),
    onSuccess: (p) => {
      setPaymentId(p.paymentId);
      setError(null);
      setOutcomeUnknown(false);
      // forget the result of any earlier attempt (otherwise the 2nd attempt's form would stay hidden).
      confirm.reset();
      // reload the booking. The server has just moved it to PAYMENT_PENDING and extended the hold
      // (10 -> 15 min), so the timer must show the new expiry, not the old one.
      void q.refetch();
    },
    onError: (e) => setError(toProblem(e).message),
  });

  const cancel = useMutation({
    mutationFn: () => api.cancelBooking(ref),
    onSuccess: (nb) => { refresh(nb); setAskCancel(false); void qc.invalidateQueries({ queryKey: ['my-bookings'] }); },
    onError: (e) => { setError(toProblem(e).message); setAskCancel(false); },
  });

  // ---- What the page shows, decided from the server's status ----
  // the server's own flag wins; the status list is only a fallback for an older backend.
  const canPay = b ? (b.canPay ?? (b.status === 'HELD' || b.status === 'PAYMENT_FAILED')) : false;
  // the card step (pick a card + Confirm) is still open: the payment exists (booking is PAYMENT_PENDING) but
  // has not been confirmed yet. Caveat: after a reload we cannot know whether Confirm was already pressed; the
  // server treats a repeated confirm of the same payment as the same payment, so it is safe.
  const awaitingCard = status === 'PAYMENT_PENDING' && !!pid && !confirm.isSuccess && !outcomeUnknown;
  // the Pay box (with the hold timer) exists only in these cases. In CONFIRMED / EXPIRED / CANCELLED /
  // REFUNDED it is gone, and with it the timer and every button that could start another payment.
  const showPayForm = canPay || awaitingCard;
  // the payment was confirmed and we are waiting for the Kafka result ("Processing..." banner).
  const processing = status === 'PAYMENT_PENDING' && !showPayForm;

  // the "taking longer than usual" clock now starts when processing starts, not while the guest is
  // still choosing a card (it used to start as soon as the status became PAYMENT_PENDING).
  useEffect(() => {
    if (processing) {
      setPendingSince((s) => s ?? Date.now());
      const id = window.setInterval(() => setNow(Date.now()), 5000);
      return () => window.clearInterval(id);
    }
    setPendingSince(null);
    return undefined;
  }, [processing]);

  // after a failed attempt drop the dead payment id, so the guest presses Pay and gets a NEW attempt
  // (before, the old id stayed and "Confirm payment" was offered for a payment that had already failed).
  useEffect(() => {
    if (status === 'PAYMENT_FAILED') {
      setPaymentId(null);
      setOutcomeUnknown(false);
    }
  }, [status]);

  if (q.isPending) return <Spinner label="Loading your booking…" />;
  if (q.isError || !b) {
    return (
      <div className="container narrow">
        <div className="card notice" role="alert">
          <h2>Booking not found</h2>
          <p className="muted">{q.isError ? toProblem(q.error).message : ''}</p>
          <Link className="btn btn-primary" to="/bookings">My bookings</Link>
        </div>
      </div>
    );
  }

  // server flag first, status list as fallback.
  const canCancel = b.canCancel ?? ['HELD', 'PAYMENT_FAILED', 'CONFIRMED'].includes(b.status);
  const slow = pendingSince !== null && now - pendingSince > SLOW_AFTER_MS;
  const freeCancel = b.freeCancellationUntil ? new Date(b.freeCancellationUntil).getTime() > Date.now() : false;
  const net = b.totalCents - b.gstCents;

  return (
    <div className="container booking-page">
      <header className="booking-head">
        <div>
          <p className="muted small">Booking reference</p>
          <h1 className="ref">{b.reference}</h1>
        </div>
        <StatusBadge status={b.status} />
      </header>

      {b.status === 'CONFIRMED' && (
        <div className="card banner banner-ok" role="status">
          <h2>You are all set 🎉</h2>
          <p>Your booking is confirmed. A confirmation email is on its way to <strong>{b.guestEmail}</strong>. Quote reference {b.reference} if you contact us.</p>
        </div>
      )}
      {b.status === 'EXPIRED' && (
        <div className="card banner banner-warn" role="status">
          {/* EXPIRED now has two causes: the hold ran out, or the 3rd payment attempt failed. The booking
              does not say which, so the text covers both. (To tell them apart, add a reason to BookingView.) */}
          <h2>This booking has ended</h2>
          <p>The hold ran out, or the payment could not be completed. The room was released so other guests can book it. You have not been charged.</p>
          <Link className="btn btn-primary" to={`/hotels/${b.hotelId}?checkIn=${b.checkIn}&checkOut=${b.checkOut}&guests=${b.guests}&rooms=${b.rooms}`}>Search again</Link>
        </div>
      )}
      {b.status === 'CANCELLED' && <div className="card banner banner-warn">This booking was cancelled.</div>}
      {b.status === 'REFUND_PENDING' && <div className="card banner banner-info">Your refund is being processed. This usually takes a few business days to reach your card.</div>}
      {b.status === 'REFUNDED' && <div className="card banner banner-info">Your payment has been refunded.</div>}

      {/* shown only while we really wait for the result (not while the guest is still choosing a card). */}
      {processing && (
        <div className="card banner banner-info" role="status">
          <Spinner label="Processing your payment. Please do not pay again." />
          {slow && <p className="small">This is taking longer than usual. You are safe to leave this page: we will email you once it is confirmed, and you will not be charged twice.</p>}
        </div>
      )}

      {b.status === 'PAYMENT_FAILED' && (
        <div className="card banner banner-bad" role="alert">
          <strong>Payment failed.</strong> {FAILURE_TEXT[b.failureCode ?? ''] ?? 'Your payment did not go through. You have not been charged.'}
        </div>
      )}

      <div className="booking-layout">
        <section className="card">
          <h2>{b.hotelName}</h2>
          {/* no empty line when the booking has no city (BookingView does not send one yet). */}
          {b.city && <p className="muted">{b.city}</p>}
          <dl className="kv">
            <dt>Room</dt><dd>{b.roomTypeName} × {b.rooms}</dd>
            <dt>Check-in</dt><dd>{formatDate(b.checkIn)}</dd>
            <dt>Check-out</dt><dd>{formatDate(b.checkOut)}</dd>
            <dt>Length</dt><dd>{plural(b.nights, 'night')} · {plural(b.guests, 'guest')}</dd>
            <dt>Guest</dt><dd>{b.guestName}<br /><span className="muted small">{b.guestEmail}</span></dd>
            <dt>Booked</dt><dd>{formatDateTime(b.createdAt)}</dd>
          </dl>
          <hr />
          <dl className="kv">
            <dt>Room charges</dt><dd>{money(net, b.currency)}</dd>
            <dt>GST (15%)</dt><dd>{money(b.gstCents, b.currency)}</dd>
            <dt><strong>Total</strong></dt><dd><strong>{money(b.totalCents, b.currency)}</strong></dd>
          </dl>
          {b.status === 'CONFIRMED' && b.freeCancellationUntil && (
            <p className="small muted">
              {/* the backend sends a plain date here, so show it as a date, not a date and time. */}
              {freeCancel ? `Free cancellation until ${formatDate(b.freeCancellationUntil)}.` : 'The free cancellation period has ended.'}
            </p>
          )}
          <div className="actions no-print">
            {b.status === 'CONFIRMED' && <button className="btn btn-ghost" onClick={() => window.print()}>Print</button>}
            {canCancel && <button className="btn btn-ghost danger-text" onClick={() => setAskCancel(true)}>Cancel booking</button>}
          </div>
        </section>

        {/* was {canPay && ...}. showPayForm = canPay OR the card step is still open. This box holds the
            timer and the pay buttons, so none of them can exist once the booking is confirmed or has ended. */}
        {showPayForm && (
          <aside className="card sticky no-print">
            <h3>Pay now</h3>
            {b.holdExpiresAt && (
              <p className="hold">
                {/* The timer is only ever drawn inside this box. When it reaches zero the booking is reloaded and
                    the server says what happened (EXPIRED, or already CONFIRMED). */}
                Room held for <Countdown until={b.holdExpiresAt} onExpire={() => void q.refetch()} />
              </p>
            )}

            {/* pid instead of paymentId, so the card step also works after a page reload. */}
            {!pid ? (
              <button className="btn btn-primary btn-lg" onClick={() => pay.mutate()} disabled={pay.isPending}>
                {pay.isPending ? 'Preparing…' : `Pay ${money(b.totalCents, b.currency)}`}
              </button>
            ) : (
              <div className="stack">
                <label>
                  <span>Test payment method</span>
                  <select value={method} onChange={(e) => setMethod(e.target.value)}>
                    {TEST_METHODS.map((m) => <option key={m.token} value={m.token}>{m.label}</option>)}
                  </select>
                </label>
                <p className="muted small">Test environment: no real card is used.</p>
                {/* The button is disabled while the call runs. Afterwards awaitingCard turns false and the whole
                    form is replaced by the "Processing" banner, so a second click is not possible. */}
                <button className="btn btn-primary btn-lg" onClick={() => confirm.mutate()} disabled={confirm.isPending}>
                  {confirm.isPending ? 'Paying…' : 'Confirm payment'}
                </button>
              </div>
            )}
            {error && <p className="form-error" role="alert">{error}</p>}
          </aside>
        )}
      </div>

      {/* !showPayForm instead of !canPay (the error is shown inside the Pay box whenever that box exists). */}
      {error && !showPayForm && <p className="form-error" role="alert">{error}</p>}

      {askCancel && (
        <ConfirmDialog
          title="Cancel this booking?"
          confirmLabel="Yes, cancel"
          danger
          busy={cancel.isPending}
          onConfirm={() => cancel.mutate()}
          onCancel={() => setAskCancel(false)}
        >
          {b.status === 'CONFIRMED'
            ? freeCancel
              ? <p>You will get a full refund to your original payment method.</p>
              : <p>The free cancellation period has ended, so you may not receive a full refund.</p>
            : <p>Your room hold will be released. You have not been charged.</p>}
        </ConfirmDialog>
      )}
    </div>
  );
}