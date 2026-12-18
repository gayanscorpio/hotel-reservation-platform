import { useEffect, useRef, useState } from 'react';

/** Counts down to an ISO instant. The server is the authority on expiry; this is only a display. */
export default function Countdown({ until, onExpire }: { until: string; onExpire?: () => void }) {
  const target = new Date(until).getTime();
  const [left, setLeft] = useState(() => Math.max(0, target - Date.now()));
  const fired = useRef(false);
  const cb = useRef(onExpire);
  cb.current = onExpire;

  useEffect(() => {
    fired.current = false;
    const tick = () => {
      const ms = Math.max(0, target - Date.now());
      setLeft(ms);
      if (ms === 0 && !fired.current) {
        fired.current = true;
        cb.current?.();
      }
    };
    tick();
    const id = window.setInterval(tick, 1000);
    return () => window.clearInterval(id);
  }, [target]);

  const s = Math.ceil(left / 1000);
  const mm = String(Math.floor(s / 60)).padStart(2, '0');
  const ss = String(s % 60).padStart(2, '0');
  return (
    <span className={`countdown ${s <= 60 ? 'countdown-low' : ''}`} aria-live="off">
      {mm}:{ss}
    </span>
  );
}
