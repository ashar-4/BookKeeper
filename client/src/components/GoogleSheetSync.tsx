import { useEffect, useState } from 'react';
import { ImportReview } from './ImportReview';
import { api } from '../api';
import type { SheetSyncConfig, ImportRow } from '../types';
import { FileSpreadsheet, RefreshCw, Unplug } from 'lucide-react';
import { cn } from '../lib/utils';
import { Card, CardContent, CardFooter, CardHeader } from './ui/card';
import { Field } from './ui/field';
import { Input } from './ui/input';
import { Button } from './ui/button';
import { Alert } from './ui/alert';
import { Badge } from './ui/badge';
import { Loading } from './ui/misc';

interface Props {
  familyId: number;
  isOwner: boolean;
  onSynced?: () => void | Promise<void>;
}

export function GoogleSheetSync({ familyId, isOwner, onSynced }: Props) {
  const [imports, setImports] = useState<ImportRow[]>([]);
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
      const [data, rows] = await Promise.all([api.getSheetSync(familyId), api.getImports(familyId)]);
      setConfig(data); setImports(rows);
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
      setMessage(`Imported ${result.imported} expense(s). ${result.rejected} row(s) need review.`);
      await load();
      if (result.imported > 0) await onSynced?.();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Sync failed');
    } finally {
      setSyncing(false);
    }
  };

  if (loading) return <Loading />;

  return (
    <div className="mx-auto flex w-full max-w-2xl flex-col gap-5"><Card>
      <CardHeader
        title={
          <span className="flex items-center gap-2">
            <FileSpreadsheet className="size-4 text-success" />
            Google Form / Sheet sync
          </span>
        }
        description="Log expenses from a Google Form on your phone without waiting for this app to load — they'll be imported automatically automatically within a few minutes while the service is running."
        action={
          config && (
            <Badge variant="brand">
              <span className="size-1.5 rounded-full bg-current" />
              Connected
            </Badge>
          )
        }
      />

      <CardContent className="flex flex-col gap-4">
        {error && <Alert>{error}</Alert>}
        {config?.last_error && <Alert>{config.last_error}</Alert>}
        {message && <Alert variant="success">{message}</Alert>}

        {config ? (
          <dl className="grid grid-cols-[auto_1fr] gap-x-6 gap-y-2 rounded-lg border border-border bg-muted/40 px-4 py-3 text-[13px] dark:bg-white/[0.015]">
            <dt className="text-muted-foreground">Sheet</dt>
            <dd className="truncate font-mono text-xs leading-5">{config.sheet_id}</dd>
            <dt className="text-muted-foreground">Tab</dt>
            <dd>{config.sheet_range}</dd>
            <dt className="text-muted-foreground">Synced through</dt>
            <dd className="font-mono text-xs leading-5 tabular-nums">Row {config.last_synced_row}</dd>
          </dl>
        ) : isOwner ? (
          <form id="sheet-sync-form" onSubmit={handleSave} className="flex flex-col gap-4">
            <Field label="Google Sheet URL or ID">
              <Input
                value={sheetUrl}
                onChange={(e) => setSheetUrl(e.target.value)}
                placeholder="https://docs.google.com/spreadsheets/d/…"
                required
                disabled={saving}
              />
            </Field>
            <Field label="Sheet tab name" hint='Optional — defaults to "Form Responses 1"'>
              <Input
                value={sheetRange}
                onChange={(e) => setSheetRange(e.target.value)}
                placeholder="Form Responses 1"
                disabled={saving}
              />
            </Field>
          </form>
        ) : (
          <p className="text-[13px] text-muted-foreground">Ask the family owner to connect a Google Sheet.</p>
        )}
      </CardContent>

      {(config || isOwner) && (
        <CardFooter className="justify-end">
          {config ? (
            <>
              {isOwner && (
                <Button variant="ghost-destructive" onClick={handleDisconnect}>
                  <Unplug />
                  Disconnect
                </Button>
              )}
              <Button onClick={handleSyncNow} disabled={syncing}>
                <RefreshCw className={cn(syncing && 'animate-spin')} />
                {syncing ? 'Syncing…' : 'Sync now'}
              </Button>
            </>
          ) : (
            <Button type="submit" form="sheet-sync-form" disabled={saving}>
              {saving ? 'Connecting…' : 'Connect'}
            </Button>
          )}
        </CardFooter>
      )}
    </Card>
      <ImportReview familyId={familyId} rows={imports} onImported={async () => { await load(); await onSynced?.(); }} />
    </div>
  );
}
