import { Link, NavLink, useNavigate } from "react-router-dom";
import { useAuth } from "../auth/AuthContext";

export default function Header() {
  const { user, ready, logout, hasRole } = useAuth();
  const navigate = useNavigate();

  async function signOut() {
    await logout();
    navigate("/");
  }

  return (
    <header className="topbar">
      <Link to="/" className="brand" aria-label="Kiwi Stays home">
        <span className="logo">⌂</span> Kiwi Stays
      </Link>
      <nav className="nav">
        <NavLink to="/" end>Search</NavLink>
        {user && <NavLink to="/bookings">My bookings</NavLink>}
        {hasRole("SUPPORT", "ADMIN") && <NavLink to="/support">Support</NavLink>}
      </nav>
      <div className="spacer" />
      {!ready ? null : user ? (
        <div className="row">
          <span className="chip" title={user.email}>{user.fullName}</span>
          <button className="btn secondary small" onClick={signOut}>Log out</button>
        </div>
      ) : (
        <Link className="btn primary small" to="/login">Log in</Link>
      )}
    </header>
  );
}
