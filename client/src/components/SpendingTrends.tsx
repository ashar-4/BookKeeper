import { useMemo } from 'react';
import Decimal from 'decimal.js-light';
import type { ExpenseSummary } from '../types';
import { ArrowDownRight, ArrowUpRight } from 'lucide-react';
import { formatCurrency } from '../lib/format';
import { cn } from '../lib/utils';
import { Card } from './ui/card';

interface Props {
  expenses: ExpenseSummary[];
  categoryId: number | null;
}

const maxAverageMonths = 6;
const monthLabel = new Intl.DateTimeFormat(undefined, { month: 'short', year: 'numeric' });

export function SpendingTrends({ expenses, categoryId }: Props) {
  const now = new Date();
  const year = now.getFullYear();
  const month = now.getMonth();
  const { currentTotal, previousTotal, changePercent, monthlyAverage, monthsTracked, averageRange } = useMemo(() => {
    let currentTotal = 0;
    let previousTotal = 0;
    let windowTotal = new Decimal(0);
    let monthsTracked = 0;
    for (const expense of expenses) {
      const [expenseYear, expenseMonth] = expense.date.split('-').map(Number);
      const monthsAgo = (year - expenseYear) * 12 + (month + 1 - expenseMonth);
      if (monthsAgo < 0) continue;
      // Tracking starts with the family's first expense, even when viewing a single category.
      monthsTracked = Math.min(maxAverageMonths, Math.max(monthsTracked, monthsAgo + 1));
      if (categoryId !== null && expense.category_id !== categoryId) continue;
      if (monthsAgo === 0) currentTotal += expense.amount;
      if (monthsAgo === 1) previousTotal += expense.amount;
      if (monthsAgo < maxAverageMonths) windowTotal = windowTotal.plus(expense.amount);
    }

    const changePercent =
      previousTotal > 0 ? Math.round(((currentTotal - previousTotal) / previousTotal) * 100) : null;
    const monthlyAverage = monthsTracked
      ? windowTotal.dividedBy(monthsTracked).toDecimalPlaces(2, Decimal.ROUND_HALF_UP).toNumber()
      : null;
    const endLabel = monthLabel.format(new Date(year, month, 1));
    const startLabel = monthLabel.format(new Date(year, month - monthsTracked + 1, 1));
    const averageRange = monthsTracked > 1 ? `${startLabel} – ${endLabel} to date` : `${endLabel} to date`;
    return { currentTotal, previousTotal, changePercent, monthlyAverage, monthsTracked, averageRange };
  }, [expenses, categoryId, year, month]);

  const trendClass =
    changePercent === null || changePercent === 0
      ? 'text-foreground'
      : changePercent > 0
        ? 'text-destructive'
        : 'text-success';
  const TrendIcon = changePercent === null || changePercent === 0 ? null : changePercent > 0 ? ArrowUpRight : ArrowDownRight;

  const stats = [
    { label: 'This month', value: formatCurrency(currentTotal) },
    { label: 'Last month', value: formatCurrency(previousTotal) },
    {
      label: 'vs last month',
      value: (
        <span className={cn('inline-flex items-center gap-0.5', trendClass)}>
          {TrendIcon && <TrendIcon className="size-4" />}
          {changePercent === null ? '—' : `${Math.abs(changePercent)}%`}
        </span>
      ),
    },
    {
      label: monthsTracked ? `${monthsTracked}-month avg` : 'Monthly avg',
      value: monthlyAverage === null ? '—' : formatCurrency(monthlyAverage),
      range: monthlyAverage === null ? undefined : averageRange,
    },
  ];

  return (
    <Card className="grid grid-cols-2 overflow-hidden md:col-span-2 md:grid-cols-4">
      {stats.map((stat, i) => (
        <div
          key={stat.label}
          className={cn(
            'flex flex-col gap-1.5 border-border px-5 py-4',
            i % 2 === 1 && 'border-l',
            i >= 2 && 'border-t md:border-t-0',
            i === 2 && 'md:border-l'
          )}
        >
          <span className="text-xs text-muted-foreground">{stat.label}</span>
          <span className="font-mono text-lg font-medium tracking-tight tabular-nums">{stat.value}</span>
          {stat.range && <span className="text-xs text-muted-foreground">{stat.range}</span>}
        </div>
      ))}
    </Card>
  );
}
