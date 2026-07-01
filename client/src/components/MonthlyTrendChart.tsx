import { useMemo } from 'react';
import { Bar, BarChart, CartesianGrid, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts';
import type { Expense } from '../types';
import { formatCurrency } from '../lib/format';
import { chartGridColor, chartTextColor, tooltipStyle } from '../lib/chartTheme';

interface Props {
  expenses: Expense[];
}

const formatMonthLabel = (month: string) => {
  const [year, m] = month.split('-');
  const date = new Date(Number(year), Number(m) - 1, 1);
  return date.toLocaleDateString(undefined, { month: 'short', year: '2-digit' });
};

export function MonthlyTrendChart({ expenses }: Props) {
  const data = useMemo(() => {
    const totals = new Map<string, number>();
    for (const expense of expenses) {
      const month = expense.date.slice(0, 7);
      totals.set(month, (totals.get(month) || 0) + expense.amount);
    }
    return [...totals.entries()]
      .sort(([a], [b]) => a.localeCompare(b))
      .slice(-12)
      .map(([month, total]) => ({ month, label: formatMonthLabel(month), total }));
  }, [expenses]);

  if (data.length === 0) {
    return <p className="empty-state">No data for this selection yet.</p>;
  }

  return (
    <ResponsiveContainer width="100%" height={260}>
      <BarChart data={data}>
        <CartesianGrid strokeDasharray="3 3" vertical={false} stroke={chartGridColor} />
        <XAxis dataKey="label" tick={{ fontSize: 12, fill: chartTextColor }} axisLine={{ stroke: chartGridColor }} tickLine={false} />
        <YAxis
          tick={{ fontSize: 12, fill: chartTextColor }}
          tickFormatter={(v) => formatCurrency(v)}
          width={70}
          axisLine={{ stroke: chartGridColor }}
          tickLine={false}
        />
        <Tooltip formatter={(value) => formatCurrency(Number(value))} cursor={{ fill: 'rgba(255,255,255,0.04)' }} {...tooltipStyle} />
        <Bar dataKey="total" fill="#6d6ff2" radius={[4, 4, 0, 0]} />
      </BarChart>
    </ResponsiveContainer>
  );
}
