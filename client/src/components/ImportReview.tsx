import { useState } from 'react';
import type { ImportRow, ExpenseInput } from '../types';
import { api } from '../api';
import { Card, CardContent, CardHeader } from './ui/card';
import { Input } from './ui/input';
import { Field } from './ui/field';
import { Button } from './ui/button';
import { Alert } from './ui/alert';

function RejectedRow({ familyId, row, onImported }: { familyId: number; row: ImportRow; onImported: () => Promise<void> }) {
  const [input, setInput] = useState<ExpenseInput>({ description: row.raw_data.description || '',
    amount: Number((row.raw_data.amount || '').replace(/[₹,\s]/g, '')) || 0,
    date: /^\d{4}-\d{2}-\d{2}$/.test(row.raw_data.date || '') ? row.raw_data.date : '',
    category_id: null, notes: row.raw_data.notes || '' });
  const [error, setError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);
  return <form className="flex flex-col gap-3 border-t border-border py-4" onSubmit={async event => {
    event.preventDefault(); setSaving(true); setError(null);
    try { await api.retryImport(familyId, row.id, input); await onImported(); }
    catch (err) { setError(err instanceof Error ? err.message : 'Import failed'); }
    finally { setSaving(false); }
  }}>
    <p className="text-sm">{row.sheet_range} · Row {row.row_number}: {row.error}</p>
    <p className="text-xs text-muted-foreground">Source category: {row.raw_data.category || 'None'}. Corrected rows are imported uncategorized.</p>
    {error && <Alert>{error}</Alert>}
    <Field label="Description"><Input required value={input.description} onChange={e => setInput({ ...input, description: e.target.value })} /></Field>
    <div className="grid grid-cols-2 gap-3">
      <Field label="Amount"><Input required type="number" step="0.01" min="0.01" value={input.amount || ''} onChange={e => setInput({ ...input, amount: Number(e.target.value) })} /></Field>
      <Field label="Date"><Input required type="date" value={input.date} onChange={e => setInput({ ...input, date: e.target.value })} /></Field>
    </div>
    <Field label="Notes"><Input value={input.notes} onChange={e => setInput({ ...input, notes: e.target.value })} /></Field>
    <Button disabled={saving} type="submit">{saving ? 'Importing…' : 'Import corrected row'}</Button>
  </form>;
}
export function ImportReview({ familyId, rows, onImported }: { familyId: number; rows: ImportRow[]; onImported: () => Promise<void> }) {
  return <Card><CardHeader title="Import review" description="Up to 100 source rows, with rejected rows shown first. Rejected rows stay available for correction; imported rows are protected against replay." />
    <CardContent>
      {!rows.length && <p className="text-sm text-muted-foreground">No recorded imports yet.</p>}
      {rows.filter(row => row.status === 'rejected').map(row => <RejectedRow key={row.id} familyId={familyId} row={row} onImported={onImported} />)}
      <ul className="space-y-2 text-sm">{rows.filter(row => row.status !== 'rejected').map(row => <li key={row.id}>{row.sheet_range} · Row {row.row_number} · {row.status === 'legacy' ? 'Previously processed' : 'Imported'}</li>)}</ul>
    </CardContent>
  </Card>;
}
