import { useEffect, useState } from 'react';
import type { Category, Expense, ExpenseInput } from '../types';
import { formatCurrency } from '../lib/format';

interface Props {
  categories: Category[];
  expenses: Expense[];
  editingExpense: Expense | null;
  onSubmit: (input: ExpenseInput) => Promise<void>;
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
      await onSubmit(form);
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
    <form className="expense-form" onSubmit={handleSubmit}>
      <h2>{editingExpense ? 'Edit Expense' : 'Add Expense'}</h2>
      {error && <div className="error">{error}</div>}
      <div className="form-row">
        <label>
          Description
          <input
            type="text"
            value={form.description}
            onChange={(e) => setForm({ ...form, description: e.target.value })}
            placeholder="e.g. Groceries"
          />
        </label>
        <label>
          Amount
          <input
            type="number"
            step="0.01"
            min="0"
            value={form.amount || ''}
            onChange={(e) => setForm({ ...form, amount: Number(e.target.value) })}
            placeholder="₹0.00"
          />
        </label>
      </div>
      <div className="form-row">
        <label>
          Category
          <select
            value={form.category_id ?? ''}
            onChange={(e) =>
              setForm({ ...form, category_id: e.target.value ? Number(e.target.value) : null })
            }
          >
            <option value="">None</option>
            {categories.map((c) => (
              <option key={c.id} value={c.id}>
                {c.name}
              </option>
            ))}
          </select>
        </label>
        <label>
          Date
          <input
            type="date"
            value={form.date}
            onChange={(e) => setForm({ ...form, date: e.target.value })}
          />
        </label>
      </div>
      <label>
        Notes
        <input
          type="text"
          value={form.notes}
          onChange={(e) => setForm({ ...form, notes: e.target.value })}
          placeholder="Optional"
        />
      </label>
      {duplicateWarning ? (
        <div className="duplicate-warning">
          <p>
            ⚠️ This looks like {duplicateWarning.length === 1 ? 'a duplicate of an existing expense' : `a duplicate of ${duplicateWarning.length} existing expenses`}:
          </p>
          <ul>
            {duplicateWarning.map((e) => (
              <li key={e.id}>
                {e.description} — {formatCurrency(e.amount)} on {e.date}
              </li>
            ))}
          </ul>
          <div className="form-actions">
            <button type="button" onClick={doSubmit} disabled={submitting}>
              Add Anyway
            </button>
            <button type="button" className="secondary" onClick={() => setDuplicateWarning(null)}>
              Cancel
            </button>
          </div>
        </div>
      ) : (
        <div className="form-actions">
          <button type="submit" disabled={submitting}>
            {editingExpense ? 'Save Changes' : 'Add Expense'}
          </button>
          {editingExpense && (
            <button type="button" className="secondary" onClick={onCancelEdit}>
              Cancel
            </button>
          )}
        </div>
      )}
    </form>
  );
}
