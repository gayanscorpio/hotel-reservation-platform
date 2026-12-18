export default function Stars({ count }: { count: number }) {
  return (
    <span className="stars" role="img" aria-label={`${count} star hotel`}>
      {'★'.repeat(count)}
      <span className="stars-off">{'★'.repeat(Math.max(0, 5 - count))}</span>
    </span>
  );
}
