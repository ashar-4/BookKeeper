import { useState } from 'react';
import { api } from '../api';
import type { Family, User } from '../types';
import { AuthShell } from './ui/misc';
import { Card, CardContent, CardFooter } from './ui/card';
import { Field } from './ui/field';
import { Input } from './ui/input';
import { Button } from './ui/button';
import { Alert } from './ui/alert';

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
    <AuthShell title="Welcome back" subtitle="Sign in to Expense Tracker">
      <Card as="form" onSubmit={handleSubmit}>
        <CardContent className="flex flex-col gap-4">
          {error && <Alert>{error}</Alert>}
          <Field label="Email">
            <Input
              type="email"
              autoFocus
              autoComplete="email"
              value={email}
              onChange={(e) => setEmail(e.target.value)}
              disabled={submitting}
              placeholder="you@example.com"
            />
          </Field>
          <Field label="Password">
            <Input
              type="password"
              autoComplete="current-password"
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              disabled={submitting}
            />
          </Field>
          <Button type="submit" size="lg" className="mt-1 w-full" disabled={submitting}>
            {submitting ? 'Signing in…' : 'Sign in'}
          </Button>
        </CardContent>
        <CardFooter className="justify-center text-[13px] text-muted-foreground">
          Don't have an account?
          <button
            type="button"
            onClick={onToggleMode}
            disabled={submitting}
            className="cursor-pointer font-medium text-foreground underline-offset-4 hover:underline"
          >
            Sign up
          </button>
        </CardFooter>
      </Card>
    </AuthShell>
  );
}
