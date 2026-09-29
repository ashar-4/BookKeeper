import { useEffect, useState } from 'react';
import { api } from '../api';
import type { Family, FamilyInvite, FamilyMember } from '../types';
import { GoogleSheetSync } from './GoogleSheetSync';

interface Props {
  family: Family;
  currentUserId: number;
  onSheetSynced?: () => void | Promise<void>;
}

export function FamilyMembers({ family, currentUserId, onSheetSynced }: Props) {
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

  if (loading) return <p>Loading...</p>;

  return (
    <div className="family-members">
      {error && <div className="error banner">{error}</div>}

      <div className="member-list">
        <h2>Members</h2>
        {members.map((member) => (
          <div key={member.id} className="member-row">
            <div className="member-info">
              <span className="member-email">{member.email}</span>
              <span className={`role-badge role-${member.role}`}>{member.role}</span>
            </div>
            {isOwner && (
              <div className="member-actions">
                <select
                  value={member.role}
                  onChange={(e) => handleRoleChange(member.id, e.target.value as 'owner' | 'member')}
                >
                  <option value="owner">Owner</option>
                  <option value="member">Member</option>
                </select>
                {member.id !== currentUserId && (
                  <button type="button" className="danger" onClick={() => handleRemove(member.id)}>
                    Remove
                  </button>
                )}
              </div>
            )}
          </div>
        ))}
      </div>

      {isOwner && (
        <>
          <div className="invite-form-card">
            <h2>Invite Someone</h2>
            <form onSubmit={handleInvite} className="invite-form">
              <label>
                Email (optional — leave blank to generate a shareable code)
                <input
                  type="email"
                  value={inviteEmail}
                  onChange={(e) => setInviteEmail(e.target.value)}
                  placeholder="someone@example.com"
                  disabled={submitting}
                />
              </label>
              <label>
                Role
                <select value={inviteRole} onChange={(e) => setInviteRole(e.target.value as 'owner' | 'member')}>
                  <option value="member">Member</option>
                  <option value="owner">Owner</option>
                </select>
              </label>
              <button type="submit" disabled={submitting}>
                {submitting ? 'Creating...' : 'Create Invite'}
              </button>
            </form>
          </div>

          {invites.length > 0 && (
            <div className="invite-list">
              <h2>Pending Invites</h2>
              {invites
                .filter((i) => !i.accepted_at)
                .map((invite) => (
                  <div key={invite.id} className="invite-row">
                    <div className="invite-info">
                      <code className="invite-code">{invite.code}</code>
                      {invite.email && <span className="invite-email">{invite.email}</span>}
                      <span className={`role-badge role-${invite.role}`}>{invite.role}</span>
                      <span className="invite-expiry">
                        expires {new Date(invite.expires_at).toLocaleDateString()}
                      </span>
                    </div>
                    <button type="button" className="danger" onClick={() => handleRevoke(invite.id)}>
                      Revoke
                    </button>
                  </div>
                ))}
            </div>
          )}

          <GoogleSheetSync familyId={family.id} onSynced={onSheetSynced} />
        </>
      )}
    </div>
  );
}
