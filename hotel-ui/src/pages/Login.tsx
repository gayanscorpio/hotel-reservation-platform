import { useState, type FormEvent } from 'react';
import { Navigate, useLocation, useNavigate } from 'react-router-dom';
import { toProblem } from '../api/http';
import { useAuth } from '../auth/AuthContext';

export default function Login() {
  const { user, login, register } = useAuth();
  const nav = useNavigate();
  const loc = useLocation();
  const from = (loc.state as { from?: string } | null)?.from ?? '/';

  const [mode, setMode] = useState<'login' | 'register'>('login');
  const [fullName, setFullName] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [fields, setFields] = useState<Record<string, string>>({});
  const [busy, setBusy] = useState(false);

  if (user) return <Navigate to={from} replace />;

  async function submit(e: FormEvent) {
    e.preventDefault();
    setError(null);
    setFields({});
    if (mode === 'register') {
      if (!fullName.trim()) return setError('Please enter your name.');
      if (password.length < 10) return setError('Password must be at least 10 characters.');
    }
    setBusy(true);
    try {
      if (mode === 'login') await login(email.trim(), password);
      else await register(email.trim(), password, fullName.trim());
      nav(from, { replace: true });
    } catch (err) {
      const p = toProblem(err);
      setFields(p.fields ?? {});
      setError(p.status === 401 ? 'Email or password is incorrect.' : p.message);
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="container narrow">
      <form className="card form-card" onSubmit={submit} noValidate>
        <h2>{mode === 'login' ? 'Sign in' : 'Create your account'}</h2>

        {mode === 'register' && (
          <label>
            <span>Full name</span>
            <input value={fullName} onChange={(e) => setFullName(e.target.value)} autoComplete="name" />
            {fields.fullName && <small className="form-error">{fields.fullName}</small>}
          </label>
        )}
        <label>
          <span>Email</span>
          <input type="email" value={email} onChange={(e) => setEmail(e.target.value)} autoComplete="email" />
          {fields.email && <small className="form-error">{fields.email}</small>}
        </label>
        <label>
          <span>Password</span>
          <input
            type="password"
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            autoComplete={mode === 'login' ? 'current-password' : 'new-password'}
          />
          {mode === 'register' && <small className="muted">At least 10 characters.</small>}
          {fields.password && <small className="form-error">{fields.password}</small>}
        </label>

        {error && <p className="form-error" role="alert">{error}</p>}

        <button className="btn btn-primary btn-lg" type="submit" disabled={busy}>
          {busy ? 'Please wait…' : mode === 'login' ? 'Sign in' : 'Create account'}
        </button>

        <p className="small center">
          {mode === 'login' ? 'New here? ' : 'Already have an account? '}
          <button type="button" className="link" onClick={() => { setMode(mode === 'login' ? 'register' : 'login'); setError(null); }}>
            {mode === 'login' ? 'Create an account' : 'Sign in'}
          </button>
        </p>

        {import.meta.env.DEV && (
          <p className="dev-hint small">
            Dev only: <code>sarah@example.com</code> / <code>Passw0rd!demo</code> (guest),{' '}
            <code>support@example.com</code> (support).
          </p>
        )}
      </form>
    </div>
  );
}
