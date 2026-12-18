import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Link } from 'react-router-dom';
import * as api from '../api/api';
import { toProblem } from '../api/http';
import Spinner from '../components/Spinner';
import StatusBadge from '../components/StatusBadge';
import { todayNz } from '../lib/dates';
import { formatDate, money, plural } from '../lib/format';
import type { Booking } from '../types';

type Tab = 'active' | 'past' | 'closed';

const CLOSED = ['EXPIRED', 'CANCELLED', 'REFUND_PENDING', 'REFUNDED'];

function tabOf(b: Booking, today: string): Tab {
  if (CLOSED.includes(b.status)) return 'closed';
  if (b.status === 'CONFIRMED' && b.checkOut <= today) return 'past';
  return 'active';
}

export default function MyBookings() {
  const [tab, setTab] = useState<Tab>('active');
  const q = useQuery({ queryKey: ['my-bookings'], queryFn: api.myBookings });

  if (q.isPending) return <Spinner label="Loading your bookings…" />;
  if (q.isError) {
    return (
      <div className="container narrow">
        <div className="card notice" role="alert">
          <p>{toProblem(q.error).message}</p>
          <button className="btn btn-primary" onClick={() => void q.refetch()}>Try again</button>
        </div>
      </div>
    );
  }

  const today = todayNz();
  const all = [...q.data].sort((a, b) => b.createdAt.localeCompare(a.createdAt));
  const counts: Record<Tab, number> = { active: 0, past: 0, closed: 0 };
  all.forEach((b) => { counts[tabOf(b, today)] += 1; });
  const list = all.filter((b) => tabOf(b, today) === tab);

  return (
    <div className="container">
      <h1>My bookings</h1>
      <div className="tabs" role="tablist">
        {(['active', 'past', 'closed'] as Tab[]).map((t) => (
          <button key={t} role="tab" aria-selected={tab === t} className={`tab ${tab === t ? 'tab-on' : ''}`} onClick={() => setTab(t)}>
            {t === 'active' ? 'Active' : t === 'past' ? 'Past stays' : 'Cancelled / expired'} ({counts[t]})
          </button>
        ))}
      </div>

      {list.length === 0 ? (
        <div className="card notice">
          <p className="muted">Nothing here yet.</p>
          {tab === 'active' && <Link className="btn btn-primary" to="/">Find a hotel</Link>}
        </div>
      ) : (
        <div className="stack">
          {list.map((b) => (
            <Link key={b.reference} to={`/bookings/${b.reference}`} className="card booking-row">
              <div>
                <strong>{b.hotelName}</strong>
                <p className="muted small">{b.city} · {b.roomTypeName}</p>
                <p className="small">{formatDate(b.checkIn)} → {formatDate(b.checkOut)} ({plural(b.nights, 'night')})</p>
              </div>
              <div className="right">
                <StatusBadge status={b.status} />
                <p><strong>{money(b.totalCents, b.currency)}</strong></p>
                <p className="muted small">{b.reference}</p>
              </div>
            </Link>
          ))}
        </div>
      )}
    </div>
  );
}
