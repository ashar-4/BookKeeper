import { useState } from 'react';
import type { Budget, Category } from '../types';
import { formatCurrency } from '../lib/format';

interface Props {
  categories: Category[];
  budgets: Budget[];
  onSetBudget: (categoryId: number, monthlyLimit: number) => Promise<void>;
  onDeleteBudget: (id: number) => Promise<void>;
}

export function Budgets({ categories, budgets, onSetBudget, onDeleteBudget }: Props) {
  const [categoryId, setCategoryId] = useState<number | ''>('');
  const [limit, setLimit] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  const budgetedCategoryIds = new Set(budgets.map((b) => b.category_id));
  const availableCategories = categories.filter((c) => !budgetedCategoryIds.has(c.id));

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    if (!categoryId) {
      setError('Select a category');
      return;
    }
    const limitNum = Number(limit);
    if (!Number.isFinite(limitNum) || limitNum <= 0) {
      setError('Monthly limit must be greater than 0');
      return;
    }
    setSubmitting(true);
    try {
      await onSetBudget(categoryId, limitNum);
      setCategoryId('');
      setLimit('');
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Something went wrong');
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div className="budgets-page">
      <form className="expense-form" onSubmit={handleSubmit}>
        <h2>Set Monthly Budget</h2>
        {error && <div className="error">{error}</div>}
        <div className="form-row">
          <label>
            Category
            <select value={categoryId} onChange={(e) => setCategoryId(e.target.value ? Number(e.target.value) : '')}>
              <option value="">Select category</option>
              {availableCategories.map((c) => (
                <option key={c.id} value={c.id}>
                  {c.name}
                </option>
              ))}
            </select>
          </label>
          <label>
            Monthly Limit
            <input
              type="number"
              step="0.01"
              min="0"
              value={limit}
              onChange={(e) => setLimit(e.target.value)}
              placeholder="₹0.00"
            />
          </label>
        </div>
        <div className="form-actions">
          <button type="submit" disabled={submitting}>
            Set Budget
          </button>
        </div>
      </form>

      <div className="budgets-list">
        <h2>Budget Progress (This Month)</h2>
        {budgets.length === 0 && <p className="empty-state">No budgets set up yet.</p>}
        {budgets.map((budget) => {
          const percentage = budget.monthly_limit > 0 ? (budget.spent / budget.monthly_limit) * 100 : 0;
          const status = percentage >= 100 ? 'over' : percentage >= 80 ? 'warning' : 'ok';
          return (
            <div key={budget.id} className="budget-row">
              <div className="budget-header">
                <div className="category-info">
                  <div className="category-color" style={{ backgroundColor: budget.category_color }} />
                  <span className="category-name">{budget.category_name}</span>
                </div>
                <div className="budget-amounts">
                  <span>
                    {formatCurrency(budget.spent)} / {formatCurrency(budget.monthly_limit)}
                  </span>
                  <button type="button" className="link danger" onClick={() => onDeleteBudget(budget.id)}>
                    Remove
                  </button>
                </div>
              </div>
              <div className="budget-bar-track">
                <div
                  className={`budget-bar-fill budget-bar-${status}`}
                  style={{ width: `${Math.min(percentage, 100)}%` }}
                />
              </div>
              <div className={`budget-percentage budget-percentage-${status}`}>{Math.round(percentage)}% used</div>
            </div>
          );
        })}
      </div>
    </div>
  );
}
