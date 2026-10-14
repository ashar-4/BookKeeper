import { useMemo } from 'react';
import { Cell, Legend, Pie, PieChart, ResponsiveContainer, Tooltip } from 'recharts';
import type { ExpenseSummary } from '../types';
import { formatCurrency } from '../lib/format';
import { legendStyle, tooltipStyle } from '../lib/chartTheme';
import { EmptyState } from './ui/alert';

interface Props {
  expenses: ExpenseSummary[];
}

export function CategoryPieChart({ expenses }: Props) {
  const data = useMemo(() => {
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
    return [...totals.values()].sort((a, b) => b.total - a.total);
  }, [expenses]);

  if (data.length === 0) {
    return <EmptyState>No data for this selection yet.</EmptyState>;
  }

  return (
    <ResponsiveContainer width="100%" height={260}>
      <PieChart>
        <Pie
          data={data}
          dataKey="total"
          nameKey="name"
          innerRadius={62}
          outerRadius={90}
          paddingAngle={2}
          cornerRadius={3}
          stroke="var(--card)"
          strokeWidth={2}
        >
          {data.map((entry) => (
            <Cell key={entry.name} fill={entry.color} />
          ))}
        </Pie>
        <Tooltip formatter={(value) => formatCurrency(Number(value))} {...tooltipStyle} />
        <Legend {...legendStyle} />
      </PieChart>
    </ResponsiveContainer>
  );
}
