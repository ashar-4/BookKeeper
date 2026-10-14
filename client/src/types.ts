export interface User {
  id: number;
  email: string;
}

export type FamilyRole = 'owner' | 'member';

export interface Family {
  id: number;
  name: string;
  user_id: number;
  created_at: string;
  role: FamilyRole;
}

export interface FamilyMember {
  id: number;
  email: string;
  role: FamilyRole;
  created_at: string;
}

export interface FamilyInvite {
  id: number;
  code: string;
  email: string | null;
  role: FamilyRole;
  created_at: string;
  expires_at: string;
  accepted_at: string | null;
}

export interface PendingInvite {
  id: number;
  code: string;
  role: FamilyRole;
  expires_at: string;
  family_id: number;
  family_name: string;
}

export interface Category {
  id: number;
  name: string;
  color: string;
  family_id: number;
}

export interface Expense {
  version: number;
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
  version?: number;
  description: string;
  amount: number;
  category_id: number | null;
  date: string;
  notes: string;
}

export type RecurringFrequency = 'weekly' | 'monthly' | 'yearly';

export interface RecurringExpense {
  version: number;
  next_due_date: string;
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

export interface SheetSyncConfig {
  sheet_id: string;
  sheet_range: string;
  last_synced_row: number;
  updated_at: string;
  last_error: string | null;
}

export interface Budget {
  id: number;
  category_id: number;
  category_name: string;
  category_color: string;
  monthly_limit: number;
  spent: number;
  upcoming: number;
  projected: number;
  alert: 'ok' | 'warning' | 'over' | 'forecast_over';
}

export interface ExpensePage {
  items: Expense[];
  nextCursor: string | null;
  total: number;
  total_amount: number;
  years: number[];
}
export type ExpenseSummary = Pick<Expense, 'date' | 'category_id' | 'category_name' | 'category_color' | 'amount'>;
export interface ImportRow {
  id: number;
  sheet_id: string;
  sheet_range: string;
  row_number: number;
  raw_data: Record<string, string>;
  status: 'imported' | 'rejected' | 'legacy';
  error: string | null;
}
