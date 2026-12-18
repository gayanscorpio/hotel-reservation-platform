import { ReactNode } from "react";
import { Navigate, useLocation } from "react-router-dom";
import Spinner from "../components/Spinner";
import { useAuth } from "./AuthContext";

/** Wraps a page that needs a login (and optionally one of the given roles). */
export default function RequireAuth({ children, roles }: { children: ReactNode; roles?: string[] }) {
  const { user, ready } = useAuth();
  const location = useLocation();

  if (!ready) return <Spinner label="Checking your session…" />;
  if (!user) return <Navigate to="/login" state={{ from: location }} replace />;
  if (roles && !user.roles.some((r) => roles.includes(r))) {
    return <div className="container"><div className="notice error">You do not have access to this page.</div></div>;
  }
  return <>{children}</>;
}
