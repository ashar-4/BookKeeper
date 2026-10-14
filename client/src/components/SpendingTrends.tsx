import { useMemo } from 'react';
import type { ExpenseSummary } from '../types';
import { ArrowDownRight, ArrowUpRight } from 'lucide-react';
import { formatCurrency } from '../lib/format';
import { cn } from '../lib/utils';
import { Card } from './ui/card';

interface Props {
  expenses: ExpenseSummary[];
}

const monthKey = (d: Date) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}`;

export function SpendingTrends({ expenses }: Props) {
  const { currentTotal, previousTotal, changePercent, sixMonthAvg } = useMemo(() => {
    const now = new Date();
    const currentMonth = monthKey(now);
    const previousMonth = monthKey(new Date(now.getFullYear(), now.getMonth() - 1, 1));

    const totalsByMonth = new Map<string, number>();
    for (const e of expenses) {
      const month = e.date.slice(0, 7);
      totalsByMonth.set(month, (totalsByMonth.get(month) || 0) + e.amount);
    }

    const currentTotal = totalsByMonth.get(currentMonth) || 0;
    const previousTotal = totalsByMonth.get(previousMonth) || 0;
    const changePercent =
      previousTotal > 0 ? Math.round(((currentTotal - previousTotal) / previousTotal) * 100) : null;

    let sixMonthSum = 0;
    for (let i = 1; i <= 6; i++) {
      const d = new Date(now.getFullYear(), now.getMonth() - i, 1);
      sixMonthSum += totalsByMonth.get(monthKey(d)) || 0;
    }

    return { currentTotal, previousTotal, changePercent, sixMonthAvg: sixMonthSum / 6 };
  }, [expenses]);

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
    { label: '6-month avg', value: formatCurrency(sixMonthAvg) },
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
        </div>
      ))}
    </Card>
  );
}
