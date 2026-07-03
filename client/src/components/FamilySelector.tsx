import { useState } from 'react';
import { api } from '../api';
import type { Family } from '../types';

interface Props {
  families: Family[];
  onSelect: (family: Family) => void;
  onCreated: (family: Family) => void;
  onLogout: () => void;
}

export function FamilySelector({ families, onSelect, onCreated, onLogout }: Props) {
  const [creating, setCreating] = useState(false);
  const [newFamilyName, setNewFamilyName] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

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

  return (
    <div className="login-screen">
      <div className="login-form family-selector">
        <h1>Expense Tracker</h1>
        <p className="subtitle">Select Family</p>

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

        <button type="button" className="secondary logout" onClick={handleLogout}>
          Logout
        </button>
      </div>
    </div>
  );
}
