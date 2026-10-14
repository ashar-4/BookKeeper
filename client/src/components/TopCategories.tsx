import { useMemo } from 'react';
import type { ExpenseSummary } from '../types';
import { formatCurrency } from '../lib/format';
import { Card, CardContent, CardHeader } from './ui/card';
import { ColorDot } from './ui/badge';

interface Props {
  expenses: ExpenseSummary[];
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
    <Card className="md:col-span-2">
      <CardHeader title="Top categories" />
      <CardContent className="flex flex-col gap-3.5 pt-4">
        {topData.map((cat) => (
          <div key={cat.name} className="flex flex-col gap-1.5">
            <div className="flex items-center justify-between gap-3 text-[13px]">
              <div className="flex min-w-0 items-center gap-2">
                <ColorDot color={cat.color} />
                <span className="truncate font-medium">{cat.name}</span>
              </div>
              <div className="flex shrink-0 items-center gap-3 font-mono tabular-nums">
                <span className="w-9 text-right text-xs text-muted-foreground">{cat.percentage}%</span>
                <span className="min-w-24 text-right font-medium">{formatCurrency(cat.total)}</span>
              </div>
            </div>
            <div className="h-1 overflow-hidden rounded-full bg-muted">
              <div className="h-full rounded-full" style={{ width: `${cat.percentage}%`, backgroundColor: cat.color }} />
            </div>
          </div>
        ))}
      </CardContent>
    </Card>
  );
}
