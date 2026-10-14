import { useEffect, useRef, useState } from 'react';
import type { Category, Expense, ExpenseInput } from '../types';
import { formatCurrency } from '../lib/format';
import { Card, CardContent, CardFooter, CardHeader } from './ui/card';
import { Field, FieldRow } from './ui/field';
import { Input, Select } from './ui/input';
import { Button } from './ui/button';
import { Alert } from './ui/alert';

interface Props {
  categories: Category[];
  expenses: Expense[];
  editingExpense: Expense | null;
  onSubmit: (input: ExpenseInput, idempotencyKey?: string) => Promise<void>;
  onCancelEdit: () => void;
}

const today = () => new Date().toISOString().slice(0, 10);

const emptyForm = (): ExpenseInput => ({
  description: '',
  amount: 0,
  category_id: null,
  date: today(),
  notes: '',
});

const findDuplicates = (form: ExpenseInput, expenses: Expense[], excludeId?: number): Expense[] =>
  expenses.filter(
    (e) =>
      e.id !== excludeId &&
      e.date === form.date &&
      Math.abs(e.amount - form.amount) < 0.01 &&
      (form.category_id === null || e.category_id === form.category_id)
  );

export function ExpenseForm({ categories, expenses, editingExpense, onSubmit, onCancelEdit }: Props) {
  const requestKey = useRef(crypto.randomUUID());
  const submittedInput = useRef('');
  const [form, setForm] = useState<ExpenseInput>(emptyForm());
  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const [duplicateWarning, setDuplicateWarning] = useState<Expense[] | null>(null);

  useEffect(() => {
    if (editingExpense) {
      setForm({
        description: editingExpense.description,
        amount: editingExpense.amount,
        category_id: editingExpense.category_id,
        date: editingExpense.date,
        notes: editingExpense.notes || '',
      });
    } else {
      setForm(emptyForm());
    }
  }, [editingExpense]);

  useEffect(() => {
    setDuplicateWarning(null);
  }, [form]);

  const doSubmit = async () => {
    setSubmitting(true);
    try {
      const serialized = JSON.stringify(form);
      if (submittedInput.current && submittedInput.current !== serialized) requestKey.current = crypto.randomUUID();
      submittedInput.current = serialized;
      await onSubmit(form, requestKey.current);
      requestKey.current = crypto.randomUUID(); submittedInput.current = '';
      setForm(emptyForm());
      setDuplicateWarning(null);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Something went wrong');
    } finally {
      setSubmitting(false);
    }
  };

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
    const duplicates = findDuplicates(form, expenses, editingExpense?.id);
    if (duplicates.length > 0) {
      setDuplicateWarning(duplicates);
      return;
    }
    await doSubmit();
  };

  return (
    <Card as="form" onSubmit={handleSubmit} className="mx-auto w-full max-w-2xl">
      <CardHeader
        title={editingExpense ? 'Edit expense' : 'Add expense'}
        description={editingExpense ? 'Update the details of this expense.' : 'Record a new expense for your family.'}
      />
      <CardContent className="flex flex-col gap-4">
        {error && <Alert>{error}</Alert>}
        <FieldRow>
          <Field label="Description" className="sm:flex-[1.6]">
            <Input
              value={form.description}
              onChange={(e) => setForm({ ...form, description: e.target.value })}
              placeholder="e.g. Groceries"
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
          <Field label="Date">
            <Input type="date" value={form.date} onChange={(e) => setForm({ ...form, date: e.target.value })} />
          </Field>
        </FieldRow>
        <Field label="Notes">
          <Input
            value={form.notes}
            onChange={(e) => setForm({ ...form, notes: e.target.value })}
            placeholder="Optional"
          />
        </Field>
        {duplicateWarning && (
          <Alert variant="warning">
            <p className="font-medium">
              This looks like{' '}
              {duplicateWarning.length === 1
                ? 'a duplicate of an existing expense'
                : `a duplicate of ${duplicateWarning.length} existing expenses`}
            </p>
            <ul className="mt-1.5 flex flex-col gap-0.5 text-foreground/80">
              {duplicateWarning.map((e) => (
                <li key={e.id} className="tabular-nums">
                  {e.description} — {formatCurrency(e.amount)} on {e.date}
                </li>
              ))}
            </ul>
          </Alert>
        )}
      </CardContent>
      <CardFooter className="justify-end">
        {duplicateWarning ? (
          <>
            <Button variant="ghost" onClick={() => setDuplicateWarning(null)}>
              Cancel
            </Button>
            <Button onClick={doSubmit} disabled={submitting}>
              Add anyway
            </Button>
          </>
        ) : (
          <>
            {editingExpense && (
              <Button variant="ghost" onClick={onCancelEdit}>
                Cancel
              </Button>
            )}
            <Button type="submit" disabled={submitting}>
              {editingExpense ? 'Save changes' : 'Add expense'}
            </Button>
          </>
        )}
      </CardFooter>
    </Card>
  );
}
