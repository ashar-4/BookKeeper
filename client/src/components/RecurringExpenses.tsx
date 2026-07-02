import { useState } from 'react';
import type { Category, RecurringExpense, RecurringExpenseInput, RecurringFrequency } from '../types';
import { formatCurrency } from '../lib/format';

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
    <div className="recurring-page">
      <form className="expense-form" onSubmit={handleSubmit}>
        <h2>Add Recurring Expense</h2>
        {error && <div className="error">{error}</div>}
        <div className="form-row">
          <label>
            Description
            <input
              type="text"
              value={form.description}
              onChange={(e) => setForm({ ...form, description: e.target.value })}
              placeholder="e.g. Rent, Wifi"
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
              onChange={(e) => setForm({ ...form, category_id: e.target.value ? Number(e.target.value) : null })}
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
            Frequency
            <select
              value={form.frequency}
              onChange={(e) => setForm({ ...form, frequency: e.target.value as RecurringFrequency })}
            >
              <option value="weekly">Weekly</option>
              <option value="monthly">Monthly</option>
              <option value="yearly">Yearly</option>
            </select>
          </label>
        </div>
        <div className="form-row">
          <label>
            Start Date
            <input
              type="date"
              value={form.start_date}
              onChange={(e) => setForm({ ...form, start_date: e.target.value })}
            />
          </label>
          <label>
            Notes
            <input
              type="text"
              value={form.notes}
              onChange={(e) => setForm({ ...form, notes: e.target.value })}
              placeholder="Optional"
            />
          </label>
        </div>
        <div className="form-actions">
          <button type="submit" disabled={submitting}>
            Add Recurring Expense
          </button>
        </div>
      </form>

      <div className="recurring-list">
        <h2>Recurring Expenses</h2>
        {recurring.length === 0 && <p className="empty-state">No recurring expenses set up yet.</p>}
        {recurring.map((rule) => (
          <div key={rule.id} className={rule.active ? 'recurring-row' : 'recurring-row inactive'}>
            <div className="recurring-info">
              <div className="recurring-title">
                <span className="recurring-description">{rule.description}</span>
                {rule.category_name && (
                  <span className="category-badge" style={{ backgroundColor: rule.category_color || '#6b7280' }}>
                    {rule.category_name}
                  </span>
                )}
              </div>
              <div className="recurring-meta">
                {FREQUENCY_LABELS[rule.frequency]} · {formatCurrency(rule.amount)}
                {rule.active && ` · Next: ${estimateNextDate(rule)}`}
                {!rule.active && ' · Paused'}
              </div>
            </div>
            <div className="recurring-actions">
              <button type="button" className="secondary" onClick={() => onToggleActive(rule)}>
                {rule.active ? 'Pause' : 'Resume'}
              </button>
              <button type="button" className="link danger" onClick={() => onDelete(rule.id)}>
                Delete
              </button>
            </div>
          </div>
        ))}
      </div>
    </div>
  );
}
