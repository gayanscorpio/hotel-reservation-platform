import { useState, type FormEvent } from 'react';
import { useQuery } from '@tanstack/react-query';
import * as api from '../api/api';
import { toProblem } from '../api/http';
import Spinner from '../components/Spinner';
import StatusBadge from '../components/StatusBadge';
import { formatDate, formatDateTime, money } from '../lib/format';

export default function Support() {
  const [input, setInput] = useState('');
  const [ref, setRef] = useState('');

  const q = useQuery({
    queryKey: ['support', ref],
    queryFn: () => api.supportBooking(ref),
    enabled: !!ref,
    retry: false,
  });

  function submit(e: FormEvent) {
    e.preventDefault();
    setRef(input.trim().toUpperCase());
  }

  const v = q.data;

  return (
    <div className="container narrow">
      <h1>Support lookup</h1>
      <form className="card search-inline" onSubmit={submit}>
        <label>
          <span>Booking reference</span>
          <input value={input} onChange={(e) => setInput(e.target.value)} placeholder="e.g. KS-7H3K9Q" />
        </label>
        <button className="btn btn-primary" type="submit" disabled={!input.trim()}>Look up</button>
      </form>

      {ref && q.isFetching && <Spinner label="Looking up…" />}
      {ref && q.isError && <div className="card notice" role="alert">{q.error && toProblem(q.error).status === 404 ? 'No booking with that reference.' : toProblem(q.error).message}</div>}

      {v && (
        <>
          <section className="card">
            <div className="booking-head">
              <h2>{v.booking.reference}</h2>
              <StatusBadge status={v.booking.status} />
            </div>
            <dl className="kv">
              <dt>Hotel</dt><dd>{v.booking.hotelName}, {v.booking.city}</dd>
              <dt>Stay</dt><dd>{formatDate(v.booking.checkIn)} → {formatDate(v.booking.checkOut)}</dd>
              <dt>Guest</dt><dd>{v.booking.guestName} ({v.booking.guestEmail})</dd>
              <dt>Total</dt><dd>{money(v.booking.totalCents, v.booking.currency)}</dd>
              <dt>Payment</dt><dd>{v.payment ? `${v.payment.status}${v.payment.failureCode ? ` (${v.payment.failureCode})` : ''}` : 'None'}</dd>
              <dt>Email</dt><dd>{v.emailStatus ?? 'Not sent yet'}</dd>
            </dl>
          </section>

          <section className="card">
            <h3>History</h3>
            <ol className="timeline">
              {v.history.map((h, i) => (
                <li key={`${h.at}-${i}`}>
                  <strong>{h.status}</strong>
                  <span className="muted small"> · {formatDateTime(h.at)}</span>
                  {h.note && <p className="small">{h.note}</p>}
                </li>
              ))}
            </ol>
          </section>
        </>
      )}
    </div>
  );
}
