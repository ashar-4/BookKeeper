import { Pencil, Repeat, Trash2 } from 'lucide-react';
import type { Expense } from '../types';
import { formatCurrency } from '../lib/format';
import { Card } from './ui/card';
import { Button } from './ui/button';
import { CategoryBadge } from './ui/badge';
import { EmptyState } from './ui/alert';

interface Props {
  expenses: Expense[];
  onEdit: (expense: Expense) => void;
  onDelete: (id: number) => void;
  totalCount: number;
  totalAmount: number;
  onLoadMore?: () => void;
  loadingMore?: boolean;
}

export function ExpenseList({ expenses, onEdit, onDelete, totalCount, totalAmount, onLoadMore, loadingMore }: Props) {
  if (expenses.length === 0) {
    return <EmptyState>No expenses match these filters.</EmptyState>;
  }

  const total = totalAmount;

  return (
    <Card className="overflow-hidden">
      <div className="flex items-center justify-between gap-4 border-b border-border px-4 py-3">
        <span className="text-[13px] text-muted-foreground">
          {totalCount} expense{totalCount !== 1 ? 's' : ''}
        </span>
        <span className="text-[13px] text-muted-foreground">
          Total{' '}
          <span className="ml-1 font-mono font-medium text-foreground tabular-nums">{formatCurrency(total)}</span>
        </span>
      </div>
      <div className="overflow-x-auto max-sm:p-2">
        <table className="responsive-table w-full border-collapse text-[13px]">
          <thead>
            <tr className="border-b border-border text-left text-xs text-subtle-foreground">
              <th className="px-4 py-2 font-medium">Date</th>
              <th className="px-4 py-2 font-medium">Description</th>
              <th className="px-4 py-2 font-medium">Category</th>
              <th className="px-4 py-2 text-right font-medium">Amount</th>
              <th className="w-px px-4 py-2">
                <span className="sr-only">Actions</span>
              </th>
            </tr>
          </thead>
          <tbody>
            {expenses.map((expense) => (
              <tr
                key={expense.id}
                className="group border-b border-border transition-colors last:border-b-0 hover:bg-accent/50"
              >
                <td data-label="Date" className="px-4 py-2.5 align-top font-mono text-xs whitespace-nowrap text-muted-foreground tabular-nums sm:pt-3">
                  {expense.date}
                </td>
                <td data-label="Description" className="px-4 py-2.5 align-top">
                  <div className="flex items-center gap-1.5 max-sm:justify-end">
                    <span className="font-medium text-foreground">{expense.description}</span>
                    {expense.recurring_id && (
                      <span title="Auto-generated from a recurring expense" className="text-subtle-foreground">
                        <Repeat className="size-3" />
                      </span>
                    )}
                  </div>
                  {expense.notes && <div className="mt-0.5 text-xs text-muted-foreground">{expense.notes}</div>}
                </td>
                <td data-label="Category" className="px-4 py-2.5 align-top">
                  {expense.category_name && (
                    <CategoryBadge name={expense.category_name} color={expense.category_color} />
                  )}
                </td>
                <td data-label="Amount" className="px-4 py-2.5 text-right align-top font-mono font-medium whitespace-nowrap tabular-nums">
                  {formatCurrency(expense.amount)}
                </td>
                <td data-label="Actions" className="px-2 py-1.5 text-right align-top whitespace-nowrap">
                  <div className="inline-flex gap-0.5 transition-opacity sm:opacity-0 sm:group-focus-within:opacity-100 sm:group-hover:opacity-100">
                    <Button variant="ghost" size="icon" className="size-7" onClick={() => onEdit(expense)} aria-label="Edit">
                      <Pencil />
                    </Button>
                    <Button
                      variant="ghost-destructive"
                      size="icon"
                      className="size-7"
                      onClick={() => onDelete(expense.id)}
                      aria-label="Delete"
                    >
                      <Trash2 />
                    </Button>
                  </div>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      {onLoadMore && <div className="p-4"><Button onClick={onLoadMore} disabled={loadingMore}>{loadingMore ? 'Loading…' : 'Load more expenses'}</Button></div>}
    </Card>
  );
}
