import { useEffect, useState } from 'react';
import { ChevronRight, KeyRound, Mail, Plus } from 'lucide-react';
import { api } from '../api';
import type { Family, PendingInvite } from '../types';
import { AuthShell } from './ui/misc';
import { Card } from './ui/card';
import { Field } from './ui/field';
import { Input } from './ui/input';
import { Button } from './ui/button';
import { Alert } from './ui/alert';
import { RoleBadge } from './ui/badge';

interface Props {
  families: Family[];
  onSelect: (family: Family) => void;
  onCreated: (family: Family) => void;
  onJoined: (family: Family) => void;
  onLogout: () => void;
}

export function FamilySelector({ families, onSelect, onCreated, onJoined, onLogout }: Props) {
  const [creating, setCreating] = useState(false);
  const [newFamilyName, setNewFamilyName] = useState('');
  const [joinCode, setJoinCode] = useState('');
  const [showJoinForm, setShowJoinForm] = useState(false);
  const [pendingInvites, setPendingInvites] = useState<PendingInvite[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [joinError, setJoinError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const [joining, setJoining] = useState(false);

  useEffect(() => {
    api.getPendingInvites().then(setPendingInvites).catch(() => {});
  }, []);

  const handleLogout = async () => {
    await api.logout();
    onLogout();
  };

  const handleCreate = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    if (!newFamilyName.trim()) {
      setError('Family name is required');
      return;
    }
    setSubmitting(true);
    try {
      const family = await api.createFamily(newFamilyName.trim());
      onCreated(family);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to create family');
    } finally {
      setSubmitting(false);
    }
  };

  const acceptCode = async (code: string) => {
    setJoinError(null);
    setJoining(true);
    try {
      const result = await api.acceptInvite(code);
      onJoined({ id: result.id, name: result.name, role: result.role, user_id: 0, created_at: '' });
    } catch (err) {
      setJoinError(err instanceof Error ? err.message : 'Failed to accept invite');
    } finally {
      setJoining(false);
    }
  };

  const handleJoinSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!joinCode.trim()) {
      setJoinError('Invite code is required');
      return;
    }
    await acceptCode(joinCode.trim());
  };

  return (
    <AuthShell title="Select a family" subtitle="Choose a shared ledger, or create a new one">
      <div className="flex flex-col gap-3">
        {pendingInvites.length > 0 && (
          <Card className="divide-y divide-border">
            {pendingInvites.map((invite) => (
              <div key={invite.id} className="flex items-center justify-between gap-3 px-4 py-3">
                <div className="flex min-w-0 items-center gap-2.5 text-[13px]">
                  <Mail className="size-4 shrink-0 text-brand" />
                  <span className="min-w-0 text-muted-foreground">
                    Invited to <span className="font-medium text-foreground">{invite.family_name}</span> as{' '}
                    {invite.role}
                  </span>
                </div>
                <Button size="sm" disabled={joining} onClick={() => acceptCode(invite.code)}>
                  Accept
                </Button>
              </div>
            ))}
          </Card>
        )}

        {families.length > 0 && (
          <Card className="overflow-hidden p-1">
            {families.map((family) => (
              <button
                key={family.id}
                type="button"
                onClick={() => onSelect(family)}
                className="group flex w-full cursor-pointer items-center justify-between gap-3 rounded-lg px-3 py-2.5 text-left text-sm transition-colors hover:bg-accent"
              >
                <span className="flex min-w-0 items-center gap-2.5">
                  <span className="flex size-6 shrink-0 items-center justify-center rounded-md border border-input bg-muted text-[11px] font-semibold text-muted-foreground uppercase">
                    {family.name.slice(0, 1)}
                  </span>
                  <span className="truncate font-medium">{family.name}</span>
                </span>
                <span className="flex items-center gap-2">
                  <RoleBadge role={family.role} />
                  <ChevronRight className="size-4 text-subtle-foreground transition-transform group-hover:translate-x-0.5 group-hover:text-foreground" />
                </span>
              </button>
            ))}
          </Card>
        )}

        {creating ? (
          <Card as="form" onSubmit={handleCreate} className="flex flex-col gap-3 p-4">
            {error && <Alert>{error}</Alert>}
            <Field label="Family name">
              <Input
                autoFocus
                value={newFamilyName}
                onChange={(e) => setNewFamilyName(e.target.value)}
                disabled={submitting}
                placeholder="e.g. Smith Family"
              />
            </Field>
            <div className="flex gap-2">
              <Button type="submit" className="flex-1" disabled={submitting}>
                {submitting ? 'Creating…' : 'Create family'}
              </Button>
              <Button
                variant="outline"
                onClick={() => {
                  setCreating(false);
                  setNewFamilyName('');
                  setError(null);
                }}
                disabled={submitting}
              >
                Cancel
              </Button>
            </div>
          </Card>
        ) : (
          <Button variant="outline" size="lg" className="w-full" onClick={() => setCreating(true)}>
            <Plus />
            Create new family
          </Button>
        )}

        {showJoinForm ? (
          <Card as="form" onSubmit={handleJoinSubmit} className="flex flex-col gap-3 p-4">
            {joinError && <Alert>{joinError}</Alert>}
            <Field label="Invite code">
              <Input
                autoFocus
                value={joinCode}
                onChange={(e) => setJoinCode(e.target.value)}
                disabled={joining}
                placeholder="e.g. 3CE9F05AF8"
                className="font-mono tracking-wider uppercase placeholder:normal-case"
              />
            </Field>
            <div className="flex gap-2">
              <Button type="submit" className="flex-1" disabled={joining}>
                {joining ? 'Joining…' : 'Join family'}
              </Button>
              <Button
                variant="outline"
                onClick={() => {
                  setShowJoinForm(false);
                  setJoinCode('');
                  setJoinError(null);
                }}
                disabled={joining}
              >
                Cancel
              </Button>
            </div>
          </Card>
        ) : (
          <Button variant="outline" size="lg" className="w-full" onClick={() => setShowJoinForm(true)}>
            <KeyRound />
            Join with invite code
          </Button>
        )}

        {!showJoinForm && joinError && <Alert>{joinError}</Alert>}

        <Button variant="ghost" size="sm" className="mx-auto mt-2" onClick={handleLogout}>
          Log out
        </Button>
      </div>
    </AuthShell>
  );
}
