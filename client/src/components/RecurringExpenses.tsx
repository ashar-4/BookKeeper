import { useState } from 'react';
import type { Category, RecurringExpense, RecurringExpenseInput, RecurringFrequency } from '../types';
import { Pause, Play, Trash2 } from 'lucide-react';
import { formatCurrency } from '../lib/format';
import { cn } from '../lib/utils';
import { Card, CardContent, CardFooter, CardHeader } from './ui/card';
import { Field, FieldRow } from './ui/field';
import { Input, Select } from './ui/input';
import { Button } from './ui/button';
import { Alert, EmptyState } from './ui/alert';
import { Badge, CategoryBadge } from './ui/badge';
import { SectionTitle } from './ui/misc';

interface Props {
  categories: Category[];
  recurring: RecurringExpense[];
  onCreate: (input: RecurringExpenseInput) => Promise<void>;
  onToggleActive: (rule: RecurringExpense) => Promise<void>;
  onDelete: (id: number) => Promise<void>;
}

const today = () => new Date().toISOString().slice(0, 10);

const emptyForm = (): RecurringExpenseInput => ({
  description: '',
  amount: 0,
  category_id: null,
  frequency: 'monthly',
  start_date: today(),
  notes: '',
});

const FREQUENCY_LABELS: Record<RecurringFrequency, string> = {
  weekly: 'Weekly',
  monthly: 'Monthly',
  yearly: 'Yearly',
};

const estimateNextDate = (rule: RecurringExpense): string => {
  const base = rule.last_generated_date || rule.start_date;
  const [y, m, d] = base.split('-').map(Number);
  const date = new Date(Date.UTC(y, m - 1, d));
  if (rule.last_generated_date) {
    if (rule.frequency === 'weekly') date.setUTCDate(date.getUTCDate() + 7);
    if (rule.frequency === 'monthly') date.setUTCMonth(date.getUTCMonth() + 1);
    if (rule.frequency === 'yearly') date.setUTCFullYear(date.getUTCFullYear() + 1);
  }
  return date.toISOString().slice(0, 10);
};

export function RecurringExpenses({ categories, recurring, onCreate, onToggleActive, onDelete }: Props) {
  const [form, setForm] = useState<RecurringExpenseInput>(emptyForm());
  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    if (!form.description.trim()) {
      setError('Description is required');
      return;
    }
    if (!form.amount || form.amount <= 0) {
      setError('Amount must be greater than 0');
      return;
    }
    setSubmitting(true);
    try {
      await onCreate(form);
      setForm(emptyForm());
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Something went wrong');
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div className="flex flex-col gap-5">
      <Card as="form" onSubmit={handleSubmit}>
        <CardHeader
          title="Add recurring expense"
          description="Automatically log bills like rent or subscriptions on a schedule."
        />
        <CardContent className="flex flex-col gap-4">
          {error && <Alert>{error}</Alert>}
          <FieldRow>
            <Field label="Description" className="sm:flex-[1.6]">
              <Input
                value={form.description}
                onChange={(e) => setForm({ ...form, description: e.target.value })}
                placeholder="e.g. Rent, Wifi"
              />
            </Field>
            <Field label="Amount">
              <Input
                type="number"
                inputMode="decimal"
                step="0.01"
                min="0"
                value={form.amount || ''}
                onChange={(e) => setForm({ ...form, amount: Number(e.target.value) })}
                placeholder="₹0.00"
                className="font-mono"
              />
            </Field>
          </FieldRow>
          <FieldRow>
            <Field label="Category">
              <Select
                value={form.category_id ?? ''}
                onChange={(e) => setForm({ ...form, category_id: e.target.value ? Number(e.target.value) : null })}
              >
                <option value="">None</option>
                {categories.map((c) => (
                  <option key={c.id} value={c.id}>
                    {c.name}
                  </option>
                ))}
              </Select>
            </Field>
            <Field label="Frequency">
              <Select
                value={form.frequency}
                onChange={(e) => setForm({ ...form, frequency: e.target.value as RecurringFrequency })}
              >
                <option value="weekly">Weekly</option>
                <option value="monthly">Monthly</option>
                <option value="yearly">Yearly</option>
              </Select>
            </Field>
          </FieldRow>
          <FieldRow>
            <Field label="Start date">
              <Input
                type="date"
                value={form.start_date}
                onChange={(e) => setForm({ ...form, start_date: e.target.value })}
              />
            </Field>
            <Field label="Notes">
              <Input
                value={form.notes}
                onChange={(e) => setForm({ ...form, notes: e.target.value })}
                placeholder="Optional"
              />
            </Field>
          </FieldRow>
        </CardContent>
        <CardFooter className="justify-end">
          <Button type="submit" disabled={submitting}>
            Add recurring expense
          </Button>
        </CardFooter>
      </Card>

      <section className="flex flex-col gap-3">
        <SectionTitle count={recurring.length}>Recurring expenses</SectionTitle>
        {recurring.length === 0 ? (
          <EmptyState>No recurring expenses set up yet.</EmptyState>
        ) : (
          <Card className="divide-y divide-border">
            {recurring.map((rule) => (
              <div
                key={rule.id}
                className="flex flex-col gap-3 px-4 py-3.5 sm:flex-row sm:items-center sm:justify-between"
              >
                <div className={cn('flex min-w-0 flex-col gap-1', !rule.active && 'opacity-55')}>
                  <div className="flex flex-wrap items-center gap-2">
                    <span className="text-sm font-medium">{rule.description}</span>
                    {rule.category_name && <CategoryBadge name={rule.category_name} color={rule.category_color} />}
                  </div>
                  <div className="flex flex-wrap items-center gap-1.5 text-xs text-muted-foreground">
                    <span>{FREQUENCY_LABELS[rule.frequency]}</span>
                    <span className="text-subtle-foreground">·</span>
                    <span className="font-mono text-foreground/90 tabular-nums">{formatCurrency(rule.amount)}</span>
                    <span className="text-subtle-foreground">·</span>
                    {rule.active ? (
                      <span className="tabular-nums">Next {estimateNextDate(rule)}</span>
                    ) : (
                      <Badge>Paused</Badge>
                    )}
                  </div>
                </div>
                <div className="flex shrink-0 gap-1.5">
                  <Button variant="outline" size="sm" onClick={() => onToggleActive(rule)}>
                    {rule.active ? <Pause /> : <Play />}
                    {rule.active ? 'Pause' : 'Resume'}
                  </Button>
                  <Button variant="ghost-destructive" size="sm" onClick={() => onDelete(rule.id)}>
                    <Trash2 />
                    Delete
                  </Button>
                </div>
              </div>
            ))}
          </Card>
        )}
      </section>
    </div>
  );
}
