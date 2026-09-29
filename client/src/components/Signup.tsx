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

export function Signup({ onSuccess, onToggleMode }: Props) {
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);

    if (!email || !password) {
      setError('Email and password required');
      return;
    }
    if (password.length < 8) {
      setError('Password must be at least 8 characters');
      return;
    }
    if (password !== confirmPassword) {
      setError('Passwords do not match');
      return;
    }

    setSubmitting(true);
    try {
      const result = await api.signup(email, password);
      onSuccess(result);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Signup failed');
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <AuthShell title="Create your account" subtitle="Start tracking expenses with your family">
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
          <Field label="Password" hint="At least 8 characters">
            <Input
              type="password"
              autoComplete="new-password"
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              disabled={submitting}
            />
          </Field>
          <Field label="Confirm password">
            <Input
              type="password"
              autoComplete="new-password"
              value={confirmPassword}
              onChange={(e) => setConfirmPassword(e.target.value)}
              disabled={submitting}
            />
          </Field>
          <Button type="submit" size="lg" className="mt-1 w-full" disabled={submitting}>
            {submitting ? 'Creating account…' : 'Create account'}
          </Button>
        </CardContent>
        <CardFooter className="justify-center text-[13px] text-muted-foreground">
          Already have an account?
          <button
            type="button"
            onClick={onToggleMode}
            disabled={submitting}
            className="cursor-pointer font-medium text-foreground underline-offset-4 hover:underline"
          >
            Sign in
          </button>
        </CardFooter>
      </Card>
    </AuthShell>
  );
}
