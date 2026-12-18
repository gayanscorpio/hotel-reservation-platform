import { money, plural } from '../lib/format';
import type { RoomOffer, RoomTypeInfo } from '../types';

interface Props {
  room: RoomTypeInfo;
  offer?: RoomOffer;
  nights: number;
  selected: boolean;
  onSelect: () => void;
}

export default function RoomRow({ room, offer, nights, selected, onSelect }: Props) {
  const available = !!offer && offer.roomsLeft > 0;
  return (
    <div className={`room-row ${selected ? 'room-selected' : ''} ${available ? '' : 'room-off'}`}>
      <div className="room-info">
        <h4>{room.name}</h4>
        <p className="muted small">{room.description}</p>
        <p className="small">
          Sleeps {room.maxGuests}
          {room.bedType ? ` · ${room.bedType}` : ''}
        </p>
        {available && offer.roomsLeft <= 3 && (
          <p className="small warn-text">Only {plural(offer.roomsLeft, 'room')} left</p>
        )}
      </div>
      <div className="room-price">
        {available ? (
          <>
            <strong className="price">{money(offer.totalCents)}</strong>
            <span className="muted small">{plural(nights, 'night')} · {money(offer.nightlyCents)} per night</span>
            <button className={`btn ${selected ? 'btn-ghost' : 'btn-primary'}`} onClick={onSelect}>
              {selected ? 'Selected ✓' : 'Select'}
            </button>
          </>
        ) : (
          <span className="badge badge-muted">Not available for these dates</span>
        )}
      </div>
    </div>
  );
}
