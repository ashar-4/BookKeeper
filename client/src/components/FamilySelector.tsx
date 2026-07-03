import { useEffect, useState } from 'react';
import { api } from '../api';
import type { Family, PendingInvite } from '../types';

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
    <div className="login-screen">
      <div className="login-form family-selector">
        <h1>Expense Tracker</h1>
        <p className="subtitle">Select Family</p>

        {pendingInvites.length > 0 && (
          <div className="pending-invites">
            {pendingInvites.map((invite) => (
              <div key={invite.id} className="pending-invite-row">
                <span>
                  Invited to <strong>{invite.family_name}</strong> as {invite.role}
                </span>
                <button type="button" disabled={joining} onClick={() => acceptCode(invite.code)}>
                  Accept
                </button>
              </div>
            ))}
          </div>
        )}

        {families.length > 0 && (
          <div className="family-list">
            {families.map((family) => (
              <button
                key={family.id}
                type="button"
                className="family-button"
                onClick={() => onSelect(family)}
              >
                {family.name}
                <span className={`role-badge role-${family.role}`}>{family.role}</span>
              </button>
            ))}
          </div>
        )}

        {creating ? (
          <form onSubmit={handleCreate} className="create-family-form">
            {error && <div className="error">{error}</div>}
            <label>
              Family Name
              <input
                type="text"
                autoFocus
                value={newFamilyName}
                onChange={(e) => setNewFamilyName(e.target.value)}
                disabled={submitting}
                placeholder="e.g. Smith Family"
              />
            </label>
            <button type="submit" disabled={submitting}>
              {submitting ? 'Creating...' : 'Create Family'}
            </button>
            <button
              type="button"
              className="secondary"
              onClick={() => {
                setCreating(false);
                setNewFamilyName('');
                setError(null);
              }}
              disabled={submitting}
            >
              Cancel
            </button>
          </form>
        ) : (
          <button type="button" className="secondary create-family-toggle" onClick={() => setCreating(true)}>
            + Create New Family
          </button>
        )}

        {showJoinForm ? (
          <form onSubmit={handleJoinSubmit} className="create-family-form">
            {joinError && <div className="error">{joinError}</div>}
            <label>
              Invite Code
              <input
                type="text"
                autoFocus
                value={joinCode}
                onChange={(e) => setJoinCode(e.target.value)}
                disabled={joining}
                placeholder="e.g. 3CE9F05AF8"
              />
            </label>
            <button type="submit" disabled={joining}>
              {joining ? 'Joining...' : 'Join Family'}
            </button>
            <button
              type="button"
              className="secondary"
              onClick={() => {
                setShowJoinForm(false);
                setJoinCode('');
                setJoinError(null);
              }}
              disabled={joining}
            >
              Cancel
            </button>
          </form>
        ) : (
          <button type="button" className="secondary create-family-toggle" onClick={() => setShowJoinForm(true)}>
            Join with Invite Code
          </button>
        )}

        <button type="button" className="secondary logout" onClick={handleLogout}>
          Logout
        </button>
      </div>
    </div>
  );
}
