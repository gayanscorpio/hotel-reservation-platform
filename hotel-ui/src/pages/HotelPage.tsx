import { useRef, useState, type FormEvent } from 'react';
import { useMutation, useQuery } from '@tanstack/react-query';
import { Link, useLocation, useNavigate, useParams, useSearchParams } from 'react-router-dom';
import * as api from '../api/api';
import { toProblem } from '../api/http';
import { useAuth } from '../auth/AuthContext';
import RoomRow from '../components/RoomRow';
import Spinner from '../components/Spinner';
import Stars from '../components/Stars';
import { nightsBetween } from '../lib/dates';
import { formatDate, money, plural } from '../lib/format';
import { newKey } from '../lib/ids';

export default function HotelPage() {
  const { id } = useParams();
  const hotelId = Number(id);
  const [sp] = useSearchParams();
  const loc = useLocation();
  const nav = useNavigate();
  const { user } = useAuth();

  const checkIn = sp.get('checkIn') ?? '';
  const checkOut = sp.get('checkOut') ?? '';
  const guests = Number(sp.get('guests') ?? 2) || 2;
  const rooms = Number(sp.get('rooms') ?? 1) || 1;
  const hasDates = !!checkIn && !!checkOut;
  const nights = hasDates ? nightsBetween(checkIn, checkOut) : 0;

  const q = useQuery({
    queryKey: ['hotel', hotelId, checkIn, checkOut, guests, rooms],
    queryFn: () => api.hotel(hotelId, hasDates ? { checkIn, checkOut, guests, rooms } : undefined),
    enabled: Number.isFinite(hotelId),
  });

  const [roomTypeId, setRoomTypeId] = useState<number | null>(null);
  const [name, setName] = useState('');
  const [email, setEmail] = useState('');
  const [error, setError] = useState<string | null>(null);

  // One key per "reserve intent". A double click or a network retry re-sends the SAME key,
  // so the server returns the same booking instead of holding two rooms.
  const idemKey = useRef<string>(newKey());

  const reserve = useMutation({
    mutationFn: () =>
      api.createBooking(
        { hotelId, roomTypeId: roomTypeId as number, checkIn, checkOut, guests, rooms, guestName: name.trim(), guestEmail: email.trim() },
        idemKey.current,
      ),
    onSuccess: (b) => nav(`/bookings/${b.reference}`),
    onError: (e) => {
      const p = toProblem(e);
      setError(p.message);
      // A definite answer from the server (4xx) means this attempt is over: use a fresh key next time.
      if (p.status >= 400 && p.status < 500) idemKey.current = newKey();
    },
  });

  function submit(e: FormEvent) {
    e.preventDefault();
    setError(null);
    if (!user) return nav('/login', { state: { from: loc.pathname + loc.search } });
    if (roomTypeId == null) return setError('Please select a room.');
    if (!name.trim()) return setError('Please enter the guest name.');
    if (!/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(email.trim())) return setError('Please enter a valid email address.');
    reserve.mutate();
  }

  if (q.isPending) return <Spinner label="Loading hotel…" />;
  if (q.isError || !q.data) {
    return (
      <div className="container narrow">
        <div className="card notice" role="alert">
          <h2>Hotel not found</h2>
          <p className="muted">{q.isError ? toProblem(q.error).message : ''}</p>
          <Link className="btn btn-primary" to="/">Back to search</Link>
        </div>
      </div>
    );
  }

  const h = q.data;
  const selectedOffer = h.offers?.find((o) => o.roomTypeId === roomTypeId);
  const prefillName = name || user?.fullName || '';
  const prefillEmail = email || user?.email || '';

  return (
    <div className="container hotel-page">
      <p className="small"><Link to="/">← Back to results</Link></p>
      <header className="hotel-head">
        <div>
          <h1>{h.name}</h1>
          <Stars count={h.stars} />
          <p className="muted">{h.address}, {h.city}</p>
        </div>
      </header>

      <div className="hotel-layout">
        <div>
          <section className="card">
            <h2>About this hotel</h2>
            <p>{h.description}</p>
            <ul className="chips">{h.amenities.map((a) => <li key={a}>{a}</li>)}</ul>
          </section>

          <section className="card">
            <h2>Choose your room</h2>
            {!hasDates && <p className="muted">Pick dates on the search page to see prices and availability.</p>}
            {h.roomTypes.map((r) => (
              <RoomRow
                key={r.id}
                room={r}
                offer={h.offers?.find((o) => o.roomTypeId === r.id)}
                nights={nights}
                selected={roomTypeId === r.id}
                onSelect={() => setRoomTypeId(r.id)}
              />
            ))}
          </section>
        </div>

        <aside className="card sticky">
          <h3>Your stay</h3>
          {hasDates ? (
            <p className="small">
              {formatDate(checkIn)} → {formatDate(checkOut)}
              <br />
              {plural(nights, 'night')} · {plural(guests, 'guest')} · {plural(rooms, 'room')}
            </p>
          ) : (
            <p className="muted small">No dates selected.</p>
          )}

          {selectedOffer && (
            <p className="summary-total">
              <span>Total (incl. GST)</span>
              <strong>{money(selectedOffer.totalCents)}</strong>
            </p>
          )}

          <form onSubmit={submit} noValidate className="stack">
            <label>
              <span>Guest name</span>
              <input value={prefillName} onChange={(e) => setName(e.target.value)} autoComplete="name" />
            </label>
            <label>
              <span>Confirmation email</span>
              <input type="email" value={prefillEmail} onChange={(e) => setEmail(e.target.value)} autoComplete="email" />
            </label>
            {error && <p className="form-error" role="alert">{error}</p>}
            <button className="btn btn-primary btn-lg" type="submit" disabled={!hasDates || reserve.isPending}>
              {reserve.isPending ? 'Holding your room…' : user ? 'Reserve and hold for 10 min' : 'Sign in to reserve'}
            </button>
            <p className="muted small">You will not be charged yet. We hold the room while you pay.</p>
          </form>
        </aside>
      </div>
    </div>
  );
}
