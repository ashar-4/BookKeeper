export interface Category {
  id: number;
  name: string;
  color: string;
}

export interface Expense {
  id: number;
  description: string;
  amount: number;
  category_id: number | null;
  category_name: string | null;
  category_color: string | null;
  date: string;
  notes: string | null;
  created_at: string;
}

export interface ExpenseInput {
  description: string;
  amount: number;
  category_id: number | null;
  date: string;
  notes: string;
}
