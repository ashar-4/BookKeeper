export interface User {
  id: number;
  email: string;
}

export interface Family {
  id: number;
  name: string;
  user_id: number;
  created_at: string;
}

export interface Category {
  id: number;
  name: string;
  color: string;
  family_id: number;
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
  recurring_id: number | null;
  created_at: string;
}

export interface ExpenseInput {
  description: string;
  amount: number;
  category_id: number | null;
  date: string;
  notes: string;
}

export type RecurringFrequency = 'weekly' | 'monthly' | 'yearly';

export interface RecurringExpense {
  id: number;
  description: string;
  amount: number;
  category_id: number | null;
  category_name: string | null;
  category_color: string | null;
  frequency: RecurringFrequency;
  start_date: string;
  last_generated_date: string | null;
  notes: string | null;
  active: boolean;
  created_at: string;
}

export interface RecurringExpenseInput {
  description: string;
  amount: number;
  category_id: number | null;
  frequency: RecurringFrequency;
  start_date: string;
  notes: string;
}

export interface Budget {
  id: number;
  category_id: number;
  category_name: string;
  category_color: string;
  monthly_limit: number;
  spent: number;
}
