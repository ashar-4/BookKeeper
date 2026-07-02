import { useMemo } from 'react';
import type { Expense } from '../types';
import { formatCurrency } from '../lib/format';

interface Props {
  expenses: Expense[];
}

export function TopCategories({ expenses }: Props) {
  const topData = useMemo(() => {
    const totals = new Map<string, { name: string; color: string; total: number }>();
    for (const expense of expenses) {
      const key = expense.category_name || 'Uncategorized';
      const color = expense.category_color || '#6b7280';
      const existing = totals.get(key);
      if (existing) {
        existing.total += expense.amount;
      } else {
        totals.set(key, { name: key, color, total: expense.amount });
      }
    }
    const grand = Array.from(totals.values()).reduce((sum, cat) => sum + cat.total, 0);
    return [...totals.values()]
      .sort((a, b) => b.total - a.total)
      .slice(0, 5)
      .map((cat) => ({ ...cat, percentage: grand > 0 ? Math.round((cat.total / grand) * 100) : 0 }));
  }, [expenses]);

  if (topData.length === 0) return null;

  return (
    <div className="top-categories">
      <h3>Top Categories</h3>
      <div className="category-list">
        {topData.map((cat) => (
          <div key={cat.name} className="category-row">
            <div className="category-info">
              <div className="category-color" style={{ backgroundColor: cat.color }} />
              <span className="category-name">{cat.name}</span>
            </div>
            <div className="category-stats">
              <span className="percentage">{cat.percentage}%</span>
              <span className="amount">{formatCurrency(cat.total)}</span>
            </div>
          </div>
        ))}
      </div>
    </div>
  );
}
