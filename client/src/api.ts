import type { Budget, Category, Expense, ExpenseInput, RecurringExpense, RecurringExpenseInput } from './types';

export class ApiError extends Error {
  status: number;
  constructor(message: string, status: number) {
    super(message);
    this.status = status;
  }
}

async function request<T>(url: string, options?: RequestInit): Promise<T> {
  const res = await fetch(url, {
    headers: { 'Content-Type': 'application/json' },
    ...options,
  });
  if (!res.ok) {
    const body = await res.json().catch(() => ({}));
    throw new ApiError(body.error || `Request failed: ${res.status}`, res.status);
  }
  if (res.status === 204) return undefined as T;
  return res.json();
}

export interface AuthStatus {
  required: boolean;
  authenticated: boolean;
}

export const api = {
  getAuthStatus: () => request<AuthStatus>('/api/auth/status'),
  login: (password: string) =>
    request<{ ok: true }>('/api/auth/login', { method: 'POST', body: JSON.stringify({ password }) }),
  logout: () => request<{ ok: true }>('/api/auth/logout', { method: 'POST' }),

  getCategories: () => request<Category[]>('/api/categories'),
  createCategory: (name: string, color: string) =>
    request<Category>('/api/categories', { method: 'POST', body: JSON.stringify({ name, color }) }),
  deleteCategory: (id: number) => request<void>(`/api/categories/${id}`, { method: 'DELETE' }),

  getExpenses: (filters: { category_id?: number; month?: string } = {}) => {
    const params = new URLSearchParams();
    if (filters.category_id) params.set('category_id', String(filters.category_id));
    if (filters.month) params.set('month', filters.month);
    const query = params.toString();
    return request<Expense[]>(`/api/expenses${query ? `?${query}` : ''}`);
  },
  createExpense: (input: ExpenseInput) =>
    request<Expense>('/api/expenses', { method: 'POST', body: JSON.stringify(input) }),
  updateExpense: (id: number, input: ExpenseInput) =>
    request<Expense>(`/api/expenses/${id}`, { method: 'PUT', body: JSON.stringify(input) }),
  deleteExpense: (id: number) => request<void>(`/api/expenses/${id}`, { method: 'DELETE' }),

  getRecurring: () => request<RecurringExpense[]>('/api/recurring'),
  createRecurring: (input: RecurringExpenseInput) =>
    request<RecurringExpense>('/api/recurring', { method: 'POST', body: JSON.stringify(input) }),
  updateRecurring: (id: number, input: Partial<RecurringExpenseInput> & { active?: boolean }) =>
    request<RecurringExpense>(`/api/recurring/${id}`, { method: 'PUT', body: JSON.stringify(input) }),
  deleteRecurring: (id: number) => request<void>(`/api/recurring/${id}`, { method: 'DELETE' }),

  getBudgets: () => request<Budget[]>('/api/budgets'),
  setBudget: (category_id: number, monthly_limit: number) =>
    request<Budget>('/api/budgets', { method: 'POST', body: JSON.stringify({ category_id, monthly_limit }) }),
  deleteBudget: (id: number) => request<void>(`/api/budgets/${id}`, { method: 'DELETE' }),
};
