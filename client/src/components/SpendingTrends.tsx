import { useMemo } from 'react';
import type { Expense } from '../types';
import { formatCurrency } from '../lib/format';

interface Props {
  expenses: Expense[];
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

  const trendClass = changePercent === null ? '' : changePercent > 0 ? 'trend-up' : changePercent < 0 ? 'trend-down' : '';
  const arrow = changePercent === null || changePercent === 0 ? '' : changePercent > 0 ? '↑' : '↓';

  return (
    <div className="spending-trends">
      <h3>Spending Trends</h3>
      <div className="trend-stats">
        <div className="trend-stat">
          <span className="trend-label">This Month</span>
          <span className="trend-value">{formatCurrency(currentTotal)}</span>
        </div>
        <div className="trend-stat">
          <span className="trend-label">Last Month</span>
          <span className="trend-value">{formatCurrency(previousTotal)}</span>
        </div>
        <div className="trend-stat">
          <span className="trend-label">vs Last Month</span>
          <span className={`trend-value ${trendClass}`}>
            {changePercent === null ? '—' : `${arrow} ${Math.abs(changePercent)}%`}
          </span>
        </div>
        <div className="trend-stat">
          <span className="trend-label">6-Month Avg</span>
          <span className="trend-value">{formatCurrency(sixMonthAvg)}</span>
        </div>
      </div>
    </div>
  );
}
