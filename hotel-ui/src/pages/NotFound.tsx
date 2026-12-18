import { Link } from 'react-router-dom';

export default function NotFound() {
  return (
    <div className="container narrow">
      <div className="card notice">
        <h2>Page not found</h2>
        <p className="muted">That page does not exist, or has moved.</p>
        <Link className="btn btn-primary" to="/">Back to search</Link>
      </div>
    </div>
  );
}
