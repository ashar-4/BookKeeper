import { useMemo } from 'react';
import { Bar, BarChart, CartesianGrid, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts';
import type { ExpenseSummary } from '../types';
import { formatCurrency } from '../lib/format';
import { chartBarColor, chartCursorColor, chartGridColor, chartTextColor, tooltipStyle } from '../lib/chartTheme';
import { EmptyState } from './ui/alert';

interface Props {
  expenses: ExpenseSummary[];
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
    return <EmptyState>No data for this selection yet.</EmptyState>;
  }

  return (
    <ResponsiveContainer width="100%" height={260}>
      <BarChart data={data} margin={{ top: 8, right: 0, left: -8, bottom: 0 }}>
        <CartesianGrid vertical={false} stroke={chartGridColor} />
        <XAxis dataKey="label" tick={{ fontSize: 11, fill: chartTextColor }} axisLine={false} tickLine={false} dy={6} />
        <YAxis
          tick={{ fontSize: 11, fill: chartTextColor }}
          tickFormatter={(v) => formatCurrency(v)}
          width={70}
          axisLine={false}
          tickLine={false}
        />
        <Tooltip formatter={(value) => formatCurrency(Number(value))} cursor={{ fill: chartCursorColor }} {...tooltipStyle} />
        <Bar dataKey="total" fill={chartBarColor} radius={[3, 3, 0, 0]} maxBarSize={36} />
      </BarChart>
    </ResponsiveContainer>
  );
}
