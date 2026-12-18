import { useState, type FormEvent } from 'react';
import { useQuery } from '@tanstack/react-query';
import * as api from '../api/api';
import { addDays, nightsBetween, todayNz } from '../lib/dates';
import type { SearchParams } from '../types';

const FALLBACK_CITIES = ['Auckland', 'Wellington', 'Christchurch', 'Queenstown', 'Rotorua', 'Dunedin', 'Nelson', 'Napier', 'Taupo'];

interface Props {
  initial?: Partial<SearchParams>;
  onSearch: (p: SearchParams) => void;
}

export default function SearchForm({ initial, onSearch }: Props) {
  const today = todayNz();
  const { data: cityList } = useQuery({ queryKey: ['cities'], queryFn: api.cities, staleTime: 3_600_000 });
  const cities = cityList && cityList.length > 0 ? cityList : FALLBACK_CITIES;

  const [city, setCity] = useState(initial?.city ?? 'Auckland');
  const [checkIn, setCheckIn] = useState(initial?.checkIn ?? addDays(today, 14));
  const [checkOut, setCheckOut] = useState(initial?.checkOut ?? addDays(today, 17));
  const [guests, setGuests] = useState(initial?.guests ?? 2);
  const [rooms, setRooms] = useState(initial?.rooms ?? 1);
  const [error, setError] = useState<string | null>(null);

  function changeCheckIn(v: string) {
    setCheckIn(v);
    // keep check-out after check-in
    if (v && nightsBetween(v, checkOut) < 1) setCheckOut(addDays(v, 1));
  }

  function submit(e: FormEvent) {
    e.preventDefault();
    const nights = nightsBetween(checkIn, checkOut);
    if (!checkIn || !checkOut) return setError('Please choose both dates.');
    if (checkIn < today) return setError('Check-in cannot be in the past.');
    if (nights < 1) return setError('Check-out must be after check-in.');
    if (nights > 28) return setError('You can book at most 28 nights at a time.');
    if (nightsBetween(today, checkIn) > 365) return setError('Bookings open up to 365 days ahead.');
    if (guests < 1 || rooms < 1) return setError('Guests and rooms must be at least 1.');
    if (rooms > guests) return setError('You cannot have more rooms than guests.');
    setError(null);
    onSearch({ city, checkIn, checkOut, guests, rooms });
  }

  return (
    <form className="search-form" onSubmit={submit} noValidate>
      <label>
        <span>Where to?</span>
        <select value={city} onChange={(e) => setCity(e.target.value)}>
          {cities.map((c) => <option key={c}>{c}</option>)}
        </select>
      </label>
      <label>
        <span>Check-in</span>
        <input type="date" min={today} value={checkIn} onChange={(e) => changeCheckIn(e.target.value)} />
      </label>
      <label>
        <span>Check-out</span>
        <input type="date" min={addDays(checkIn || today, 1)} value={checkOut} onChange={(e) => setCheckOut(e.target.value)} />
      </label>
      <label>
        <span>Guests</span>
        <input type="number" min={1} max={12} value={guests} onChange={(e) => setGuests(Number(e.target.value))} />
      </label>
      <label>
        <span>Rooms</span>
        <input type="number" min={1} max={6} value={rooms} onChange={(e) => setRooms(Number(e.target.value))} />
      </label>
      <button className="btn btn-primary btn-lg" type="submit">Search</button>
      {error && <p className="form-error full" role="alert">{error}</p>}
    </form>
  );
}
