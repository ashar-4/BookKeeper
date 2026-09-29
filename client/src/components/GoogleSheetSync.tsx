import { useEffect, useState } from 'react';
import { api } from '../api';
import type { SheetSyncConfig } from '../types';

interface Props {
  familyId: number;
  isOwner: boolean;
  onSynced?: () => void | Promise<void>;
}

export function GoogleSheetSync({ familyId, isOwner, onSynced }: Props) {
  const [config, setConfig] = useState<SheetSyncConfig | null>(null);
  const [sheetUrl, setSheetUrl] = useState('');
  const [sheetRange, setSheetRange] = useState('');
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [syncing, setSyncing] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [message, setMessage] = useState<string | null>(null);

  const load = async () => {
    setLoading(true);
    try {
      const data = await api.getSheetSync(familyId);
      setConfig(data);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to load Google Sheet settings');
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    load();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [familyId]);

  const handleSave = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    setMessage(null);
    setSaving(true);
    try {
      await api.saveSheetSync(familyId, sheetUrl.trim(), sheetRange.trim() || undefined);
      setSheetUrl('');
      setSheetRange('');
      await load();
      setMessage('Google Sheet connected.');
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to connect Google Sheet');
    } finally {
      setSaving(false);
    }
  };

  const handleDisconnect = async () => {
    if (!confirm('Disconnect this Google Sheet? Expenses already imported will stay.')) return;
    setError(null);
    try {
      await api.deleteSheetSync(familyId);
      await load();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to disconnect Google Sheet');
    }
  };

  const handleSyncNow = async () => {
    setError(null);
    setMessage(null);
    setSyncing(true);
    try {
      const result = await api.syncSheetNow(familyId);
      setMessage(result.imported > 0 ? `Imported ${result.imported} new expense(s).` : 'No new form responses to import.');
      await load();
      if (result.imported > 0) await onSynced?.();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Sync failed');
    } finally {
      setSyncing(false);
    }
  };

  if (loading) return null;

  return (
    <div className="invite-form-card">
      <h2>Google Form / Sheet Sync</h2>
      <p className="hint">
        Log expenses from a Google Form on your phone without waiting for this app to load — they'll be imported
        automatically next time anyone opens it.
      </p>

      {error && <div className="error banner">{error}</div>}
      {message && <p className="hint">{message}</p>}

      {config ? (
        <div>
          <p className="hint">
            Connected to sheet <code>{config.sheet_id}</code> (tab: {config.sheet_range}). Last synced through row{' '}
            {config.last_synced_row}.
          </p>
          <div className="member-actions">
            <button type="button" onClick={handleSyncNow} disabled={syncing}>
              {syncing ? 'Syncing...' : 'Sync Now'}
            </button>
            {isOwner && (
              <button type="button" className="danger" onClick={handleDisconnect}>
                Disconnect
              </button>
            )}
          </div>
        </div>
      ) : isOwner ? (
        <form onSubmit={handleSave} className="invite-form">
          <label>
            Google Sheet URL or ID
            <input
              type="text"
              value={sheetUrl}
              onChange={(e) => setSheetUrl(e.target.value)}
              placeholder="https://docs.google.com/spreadsheets/d/..."
              required
              disabled={saving}
            />
          </label>
          <label>
            Sheet tab name (optional, defaults to "Form Responses 1")
            <input
              type="text"
              value={sheetRange}
              onChange={(e) => setSheetRange(e.target.value)}
              placeholder="Form Responses 1"
              disabled={saving}
            />
          </label>
          <button type="submit" disabled={saving}>
            {saving ? 'Connecting...' : 'Connect'}
          </button>
        </form>
      ) : (
        <p className="hint">Ask the family owner to connect a Google Sheet.</p>
      )}
    </div>
  );
}
