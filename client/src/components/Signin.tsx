import { useState } from 'react';
import { api } from '../api';
import type { Family, User } from '../types';

interface Props {
  onSuccess: (result: { user: User; families: Family[] }) => void;
  onToggleMode: () => void;
}

export function Signin({ onSuccess, onToggleMode }: Props) {
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);

    if (!email || !password) {
      setError('Email and password required');
      return;
    }

    setSubmitting(true);
    try {
      const result = await api.signin(email, password);
      onSuccess(result);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Sign in failed');
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div className="login-screen">
      <form className="login-form" onSubmit={handleSubmit}>
        <h1>Expense Tracker</h1>
        <p className="subtitle">Sign In</p>
        {error && <div className="error">{error}</div>}
        <label>
          Email
          <input
            type="email"
            autoFocus
            value={email}
            onChange={(e) => setEmail(e.target.value)}
            disabled={submitting}
          />
        </label>
        <label>
          Password
          <input
            type="password"
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            disabled={submitting}
          />
        </label>
        <button type="submit" disabled={submitting}>
          {submitting ? 'Signing in...' : 'Sign In'}
        </button>
        <button type="button" className="secondary" onClick={onToggleMode} disabled={submitting}>
          Don't have an account? Sign Up
        </button>
      </form>
    </div>
  );
}
