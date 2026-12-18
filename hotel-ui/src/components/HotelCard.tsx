import { Link } from 'react-router-dom';
import { money } from '../lib/format';
import type { HotelOffer, SearchParams } from '../types';
import Stars from './Stars';

export default function HotelCard({ offer, search }: { offer: HotelOffer; search: SearchParams }) {
  const qs = new URLSearchParams({
    checkIn: search.checkIn,
    checkOut: search.checkOut,
    guests: String(search.guests),
    rooms: String(search.rooms),
  });
  const soldOut = offer.rooms.length === 0;

  return (
    <article className="card hotel-card">
      <div
        className="hotel-photo"
        style={offer.imageUrl ? { backgroundImage: `url(${offer.imageUrl})` } : undefined}
        aria-hidden="true"
      >
        {!offer.imageUrl && <span>{offer.city}</span>}
      </div>
      <div className="hotel-body">
        <h3>{offer.name}</h3>
        <Stars count={offer.stars} />
        <p className="muted small">{offer.address}</p>
        <ul className="chips">
          {offer.amenities.slice(0, 5).map((a) => <li key={a}>{a}</li>)}
        </ul>
      </div>
      <div className="hotel-price">
        {soldOut ? (
          <span className="badge badge-muted">Sold out</span>
        ) : (
          <>
            <span className="muted small">from</span>
            <strong className="price">{money(offer.fromNightlyCents)}</strong>
            <span className="muted small">per night</span>
            <Link className="btn btn-primary" to={`/hotels/${offer.hotelId}?${qs.toString()}`}>View rooms</Link>
          </>
        )}
      </div>
    </article>
  );
}
