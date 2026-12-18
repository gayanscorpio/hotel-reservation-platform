const nzd = new Intl.NumberFormat("en-NZ", { style: "currency", currency: "NZD" });

/** 12345 -> "$123.45". Money is always integer cents in the backend; it is only turned into text here. */
export const money = (cents: number): string => nzd.format(cents / 100);

/** "2027-01-14" -> "Thu, 14 Jan 2027" (no time zone shift: it is a calendar date, not a moment). */
export function formatDate(iso: string): string {
  const [y, m, d] = iso.split("-").map(Number);
  return new Date(Date.UTC(y, m - 1, d)).toLocaleDateString("en-NZ", {
    weekday: "short", day: "numeric", month: "short", year: "numeric", timeZone: "UTC",
  });
}

/** A moment (ISO instant) shown in New Zealand time. */
export function formatDateTime(iso: string): string {
  return new Date(iso).toLocaleString("en-NZ", { timeZone: "Pacific/Auckland", dateStyle: "medium", timeStyle: "short" });
}

export const plural = (n: number, word: string): string => `${n} ${word}${n === 1 ? "" : "s"}`;
