import { useEffect, useState } from 'react';
import { api } from '../api';
import type { Family, FamilyInvite, FamilyMember } from '../types';
import { UserPlus } from 'lucide-react';
import { Card, CardContent, CardFooter, CardHeader } from './ui/card';
import { Field, FieldRow } from './ui/field';
import { Input, Select } from './ui/input';
import { Button } from './ui/button';
import { Alert } from './ui/alert';
import { RoleBadge } from './ui/badge';
import { Loading, SectionTitle } from './ui/misc';

interface Props {
  family: Family;
  currentUserId: number;
}

export function FamilyMembers({ family, currentUserId }: Props) {
  const [members, setMembers] = useState<FamilyMember[]>([]);
  const [invites, setInvites] = useState<FamilyInvite[]>([]);
  const [inviteEmail, setInviteEmail] = useState('');
  const [inviteRole, setInviteRole] = useState<'owner' | 'member'>('member');
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  const [submitting, setSubmitting] = useState(false);

  const isOwner = family.role === 'owner';

  const load = async () => {
    setLoading(true);
    try {
      const membersData = await api.getMembers(family.id);
      setMembers(membersData);
      if (isOwner) {
        setInvites(await api.getInvites(family.id));
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to load members');
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    load();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [family.id]);

  const handleInvite = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    setSubmitting(true);
    try {
      await api.createInvite(family.id, inviteEmail.trim(), inviteRole);
      setInviteEmail('');
      setInviteRole('member');
      await load();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to create invite');
    } finally {
      setSubmitting(false);
    }
  };

  const handleRevoke = async (inviteId: number) => {
    if (!confirm('Revoke this invite?')) return;
    await api.deleteInvite(family.id, inviteId);
    await load();
  };

  const handleRoleChange = async (userId: number, role: 'owner' | 'member') => {
    try {
      await api.updateMemberRole(family.id, userId, role);
      await load();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to update role');
    }
  };

  const handleRemove = async (userId: number) => {
    if (!confirm('Remove this member from the family?')) return;
    try {
      await api.removeMember(family.id, userId);
      await load();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to remove member');
    }
  };

  if (loading) return <Loading />;

  const pendingInvites = invites.filter((i) => !i.accepted_at);

  return (
    <div className="flex flex-col gap-5">
      {error && <Alert>{error}</Alert>}

      <section className="flex flex-col gap-3">
        <SectionTitle count={members.length}>Members</SectionTitle>
        <Card className="divide-y divide-border">
          {members.map((member) => (
            <div
              key={member.id}
              className="flex flex-col gap-3 px-4 py-3 sm:flex-row sm:items-center sm:justify-between"
            >
              <div className="flex min-w-0 items-center gap-3">
                <span className="flex size-7 shrink-0 items-center justify-center rounded-full border border-input bg-muted text-xs font-medium text-muted-foreground uppercase">
                  {member.email.slice(0, 1)}
                </span>
                <span className="truncate text-[13px] font-medium">{member.email}</span>
                {member.id === currentUserId && <span className="text-xs text-subtle-foreground">You</span>}
                <RoleBadge role={member.role} />
              </div>
              {isOwner && (
                <div className="flex shrink-0 items-center gap-1.5">
                  <Select
                    value={member.role}
                    onChange={(e) => handleRoleChange(member.id, e.target.value as 'owner' | 'member')}
                    className="h-7 w-28 text-xs"
                    aria-label={`Role for ${member.email}`}
                  >
                    <option value="owner">Owner</option>
                    <option value="member">Member</option>
                  </Select>
                  {member.id !== currentUserId && (
                    <Button variant="ghost-destructive" size="sm" onClick={() => handleRemove(member.id)}>
                      Remove
                    </Button>
                  )}
                </div>
              )}
            </div>
          ))}
        </Card>
      </section>

      {isOwner && (
        <>
          <Card as="form" onSubmit={handleInvite}>
            <CardHeader
              title="Invite someone"
              description="Leave the email blank to generate a shareable invite code."
            />
            <CardContent>
              <FieldRow>
                <Field label="Email" className="sm:flex-[2]">
                  <Input
                    type="email"
                    value={inviteEmail}
                    onChange={(e) => setInviteEmail(e.target.value)}
                    placeholder="someone@example.com (optional)"
                    disabled={submitting}
                  />
                </Field>
                <Field label="Role">
                  <Select value={inviteRole} onChange={(e) => setInviteRole(e.target.value as 'owner' | 'member')}>
                    <option value="member">Member</option>
                    <option value="owner">Owner</option>
                  </Select>
                </Field>
              </FieldRow>
            </CardContent>
            <CardFooter className="justify-end">
              <Button type="submit" disabled={submitting}>
                <UserPlus />
                {submitting ? 'Creating…' : 'Create invite'}
              </Button>
            </CardFooter>
          </Card>

          {pendingInvites.length > 0 && (
            <section className="flex flex-col gap-3">
              <SectionTitle count={pendingInvites.length}>Pending invites</SectionTitle>
              <Card className="divide-y divide-border">
                {pendingInvites.map((invite) => (
                  <div key={invite.id} className="flex items-center justify-between gap-3 px-4 py-3">
                    <div className="flex min-w-0 flex-wrap items-center gap-2 text-xs">
                      <code className="rounded-md border border-input bg-muted px-1.5 py-0.5 font-mono text-[12px] tracking-wider text-foreground">
                        {invite.code}
                      </code>
                      {invite.email && <span className="text-muted-foreground">{invite.email}</span>}
                      <RoleBadge role={invite.role} />
                      <span className="text-subtle-foreground">
                        Expires {new Date(invite.expires_at).toLocaleDateString()}
                      </span>
                    </div>
                    <Button variant="ghost-destructive" size="sm" onClick={() => handleRevoke(invite.id)}>
                      Revoke
                    </Button>
                  </div>
                ))}
              </Card>
            </section>
          )}
        </>
      )}
    </div>
  );
}
