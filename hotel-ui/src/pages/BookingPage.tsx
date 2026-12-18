import { useEffect, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Link, useParams } from 'react-router-dom';
import * as api from '../api/api';
import { toProblem } from '../api/http';
import ConfirmDialog from '../components/ConfirmDialog';
import Countdown from '../components/Countdown';
import Spinner from '../components/Spinner';
import StatusBadge from '../components/StatusBadge';
import { formatDate, formatDateTime, money, plural } from '../lib/format';
import type { Booking } from '../types';

// Test cards understood by the simulated payment provider (dev only).
const TEST_METHODS = [
  { token: 'tok_success', label: 'Visa ending 4242 (succeeds)' },
  { token: 'tok_declined', label: 'Card that is declined' },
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

  const q = useQuery({
    queryKey: ['booking', ref],
    queryFn: () => api.booking(ref),
    // While the payment is being processed the saga finishes asynchronously over Kafka, so poll.
    refetchInterval: (query) => (query.state.data?.status === 'PAYMENT_PENDING' ? POLL_MS : false),
  });
  const b = q.data;

  useEffect(() => {
    if (b?.status === 'PAYMENT_PENDING') {
      setPendingSince((s) => s ?? Date.now());
      const id = window.setInterval(() => setNow(Date.now()), 5000);
      return () => window.clearInterval(id);
    }
    setPendingSince(null);
    return undefined;
  }, [b?.status]);

  const refresh = (nb: Booking) => qc.setQueryData(['booking', ref], nb);

  const pay = useMutation({
    mutationFn: () => api.payBooking(ref),
    onSuccess: (p) => { setPaymentId(p.paymentId); setError(null); },
    onError: (e) => setError(toProblem(e).message),
  });

  const confirm = useMutation({
    mutationFn: () => api.confirmPayment(paymentId as string, method),
    onSuccess: () => { setError(null); void q.refetch(); },
    onError: (e) => {
      // A timeout here does NOT mean the payment failed: the saga will resolve it. Just keep polling.
      const p = toProblem(e);
      setError(p.status === 0 || p.status >= 500 ? 'We have not heard back yet. Checking your payment…' : p.message);
      void q.refetch();
    },
  });

  const cancel = useMutation({
    mutationFn: () => api.cancelBooking(ref),
    onSuccess: (nb) => { refresh(nb); setAskCancel(false); void qc.invalidateQueries({ queryKey: ['my-bookings'] }); },
    onError: (e) => { setError(toProblem(e).message); setAskCancel(false); },
  });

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

  const canPay = b.status === 'HELD' || b.status === 'PAYMENT_FAILED';
  const canCancel = ['HELD', 'PAYMENT_FAILED', 'CONFIRMED'].includes(b.status);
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
          <h2>Your hold expired</h2>
          <p>The room was released so other guests can book it. You have not been charged.</p>
          <Link className="btn btn-primary" to={`/hotels/${b.hotelId}?checkIn=${b.checkIn}&checkOut=${b.checkOut}&guests=${b.guests}&rooms=${b.rooms}`}>Search again</Link>
        </div>
      )}
      {b.status === 'CANCELLED' && <div className="card banner banner-warn">This booking was cancelled.</div>}
      {b.status === 'REFUND_PENDING' && <div className="card banner banner-info">Your refund is being processed. This usually takes a few business days to reach your card.</div>}
      {b.status === 'REFUNDED' && <div className="card banner banner-info">Your payment has been refunded.</div>}

      {b.status === 'PAYMENT_PENDING' && (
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
          <p className="muted">{b.city}</p>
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
              {freeCancel ? `Free cancellation until ${formatDateTime(b.freeCancellationUntil)}.` : 'The free cancellation period has ended.'}
            </p>
          )}
          <div className="actions no-print">
            {b.status === 'CONFIRMED' && <button className="btn btn-ghost" onClick={() => window.print()}>Print</button>}
            {canCancel && <button className="btn btn-ghost danger-text" onClick={() => setAskCancel(true)}>Cancel booking</button>}
          </div>
        </section>

        {canPay && (
          <aside className="card sticky no-print">
            <h3>Pay now</h3>
            {b.holdExpiresAt && (
              <p className="hold">
                Room held for <Countdown until={b.holdExpiresAt} onExpire={() => void q.refetch()} />
              </p>
            )}

            {!paymentId ? (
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
                <button className="btn btn-primary btn-lg" onClick={() => confirm.mutate()} disabled={confirm.isPending}>
                  {confirm.isPending ? 'Paying…' : 'Confirm payment'}
                </button>
              </div>
            )}
            {error && <p className="form-error" role="alert">{error}</p>}
          </aside>
        )}
      </div>

      {error && !canPay && <p className="form-error" role="alert">{error}</p>}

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
