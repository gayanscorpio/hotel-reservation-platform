import type { BookingStatus } from '../types';

const MAP: Record<BookingStatus, { text: string; tone: 'ok' | 'warn' | 'bad' | 'info' | 'muted' }> = {
  HELD: { text: 'Held, awaiting payment', tone: 'warn' },
  PAYMENT_PENDING: { text: 'Processing payment', tone: 'info' },
  PAYMENT_FAILED: { text: 'Payment failed', tone: 'bad' },
  CONFIRMED: { text: 'Confirmed', tone: 'ok' },
  EXPIRED: { text: 'Hold expired', tone: 'muted' },
  CANCELLED: { text: 'Cancelled', tone: 'muted' },
  REFUND_PENDING: { text: 'Refund in progress', tone: 'info' },
  REFUNDED: { text: 'Refunded', tone: 'muted' },
};

export default function StatusBadge({ status }: { status: BookingStatus }) {
  const m = MAP[status] ?? { text: status, tone: 'muted' as const };
  return <span className={`badge badge-${m.tone}`}>{m.text}</span>;
}
