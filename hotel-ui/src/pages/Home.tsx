import { useMemo, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { useSearchParams } from 'react-router-dom';
import * as api from '../api/api';
import { toProblem } from '../api/http';
import HotelCard from '../components/HotelCard';
import SearchForm from '../components/SearchForm';
import { nightsBetween } from '../lib/dates';
import { plural } from '../lib/format';
import type { SearchParams } from '../types';

type Sort = 'price' | 'stars' | 'name';

const QUICK_CITIES = ['Auckland', 'Queenstown', 'Wellington', 'Rotorua'];

function readParams(sp: URLSearchParams): SearchParams | null {
  const city = sp.get('city');
  const checkIn = sp.get('checkIn');
  const checkOut = sp.get('checkOut');
  if (!city || !checkIn || !checkOut) return null;
  return { city, checkIn, checkOut, guests: Number(sp.get('guests') ?? 2) || 2, rooms: Number(sp.get('rooms') ?? 1) || 1 };
}

export default function Home() {
  // The search lives in the URL, so results can be bookmarked, shared, and survive refresh/back.
  const [sp, setSp] = useSearchParams();
  const search = readParams(sp);

  const [sort, setSort] = useState<Sort>('price');
  const [minStars, setMinStars] = useState(0);
  const [amenity, setAmenity] = useState('');

  const q = useQuery({
    queryKey: ['search', search],
    queryFn: () => api.search(search as SearchParams),
    enabled: !!search,
  });

  const allAmenities = useMemo(() => {
    const s = new Set<string>();
    q.data?.forEach((h) => h.amenities.forEach((a) => s.add(a)));
    return Array.from(s).sort();
  }, [q.data]);

  const shown = useMemo(() => {
    const list = (q.data ?? []).filter((h) => h.stars >= minStars && (!amenity || h.amenities.includes(amenity)));
    const available = list.filter((h) => h.rooms.length > 0);
    const soldOut = list.filter((h) => h.rooms.length === 0);
    const cmp: Record<Sort, (a: typeof list[number], b: typeof list[number]) => number> = {
      price: (a, b) => a.fromNightlyCents - b.fromNightlyCents,
      stars: (a, b) => b.stars - a.stars || a.fromNightlyCents - b.fromNightlyCents,
      name: (a, b) => a.name.localeCompare(b.name),
    };
    return [...available.sort(cmp[sort]), ...soldOut];
  }, [q.data, sort, minStars, amenity]);

  function run(p: SearchParams) {
    setSp({ city: p.city, checkIn: p.checkIn, checkOut: p.checkOut, guests: String(p.guests), rooms: String(p.rooms) });
  }

  return (
    <>
      <section className="hero">
        <div className="container">
          <h1>Find your stay in Aotearoa</h1>
          <p className="hero-sub">From Auckland to Queenstown: book in minutes, free cancellation up to 2 days before.</p>
          <SearchForm key={sp.toString()} initial={search ?? undefined} onSearch={run} />
          {!search && (
            <div className="quick">
              <span className="small">Popular:</span>
              {QUICK_CITIES.map((c) => (
                <button key={c} className="chip-btn" onClick={() => document.querySelector<HTMLSelectElement>('.search-form select')?.focus()}>
                  {c}
                </button>
              ))}
            </div>
          )}
        </div>
      </section>

      <section className="container results">
        {!search && (
          <div className="card notice">
            <h2>Where would you like to stay?</h2>
            <p className="muted">Choose a city and your dates above to see available hotels.</p>
          </div>
        )}

        {search && q.isPending && (
          <div className="results-list" aria-busy="true">
            {[0, 1, 2].map((i) => <div key={i} className="card skeleton" />)}
          </div>
        )}

        {search && q.isError && (
          <div className="card notice" role="alert">
            <h2>We could not load hotels</h2>
            <p className="muted">{toProblem(q.error).message}</p>
            <button className="btn btn-primary" onClick={() => void q.refetch()}>Try again</button>
          </div>
        )}

        {search && q.data && (
          <>
            <div className="results-head">
              <div>
                <h2>{search.city}</h2>
                <p className="muted small">
                  {plural(nightsBetween(search.checkIn, search.checkOut), 'night')} · {plural(search.guests, 'guest')} · {plural(search.rooms, 'room')} ·{' '}
                  {plural(shown.length, 'hotel')}
                </p>
              </div>
              <div className="filters">
                <label>
                  <span>Sort</span>
                  <select value={sort} onChange={(e) => setSort(e.target.value as Sort)}>
                    <option value="price">Lowest price</option>
                    <option value="stars">Star rating</option>
                    <option value="name">Name</option>
                  </select>
                </label>
                <label>
                  <span>Min stars</span>
                  <select value={minStars} onChange={(e) => setMinStars(Number(e.target.value))}>
                    <option value={0}>Any</option>
                    {[3, 4, 5].map((s) => <option key={s} value={s}>{s}+</option>)}
                  </select>
                </label>
                <label>
                  <span>Amenity</span>
                  <select value={amenity} onChange={(e) => setAmenity(e.target.value)}>
                    <option value="">Any</option>
                    {allAmenities.map((a) => <option key={a}>{a}</option>)}
                  </select>
                </label>
              </div>
            </div>

            {shown.length === 0 ? (
              <div className="card notice">
                <h3>No hotels match</h3>
                <p className="muted">Try other dates, fewer rooms, or clear the filters.</p>
              </div>
            ) : (
              <div className="results-list">
                {shown.map((h) => <HotelCard key={h.hotelId} offer={h} search={search} />)}
              </div>
            )}
          </>
        )}
      </section>
    </>
  );
}
