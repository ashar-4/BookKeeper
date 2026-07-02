import type { Expense } from '../types';
import { formatCurrency } from '../lib/format';

interface Props {
  expenses: Expense[];
  onEdit: (expense: Expense) => void;
  onDelete: (id: number) => void;
}

export function ExpenseList({ expenses, onEdit, onDelete }: Props) {
  if (expenses.length === 0) {
    return <p className="empty-state">No expenses yet. Add one above to get started.</p>;
  }

  const total = expenses.reduce((sum, e) => sum + e.amount, 0);

  return (
    <div className="expense-list">
      <div className="list-header">
        <span>{expenses.length} expense{expenses.length !== 1 ? 's' : ''}</span>
        <span className="total">Total: {formatCurrency(total)}</span>
      </div>
      <div className="table-scroll">
        <table>
          <thead>
            <tr>
              <th>Date</th>
              <th>Description</th>
              <th>Category</th>
              <th className="amount-col">Amount</th>
              <th></th>
            </tr>
          </thead>
          <tbody>
            {expenses.map((expense) => (
              <tr key={expense.id}>
                <td data-label="Date">{expense.date}</td>
                <td data-label="Description">
                  {expense.description}
                  {expense.recurring_id && <span className="recurring-tag" title="Auto-generated from a recurring expense">🔁</span>}
                  {expense.notes && <div className="notes">{expense.notes}</div>}
                </td>
                <td data-label="Category">
                  {expense.category_name && (
                    <span
                      className="category-badge"
                      style={{ backgroundColor: expense.category_color || '#6b7280' }}
                    >
                      {expense.category_name}
                    </span>
                  )}
                </td>
                <td className="amount-col" data-label="Amount">{formatCurrency(expense.amount)}</td>
                <td className="actions-col" data-label="Actions">
                  <button className="link" onClick={() => onEdit(expense)}>
                    Edit
                  </button>
                  <button className="link danger" onClick={() => onDelete(expense.id)}>
                    Delete
                  </button>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </div>
  );
}
