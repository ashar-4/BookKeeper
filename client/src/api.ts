import type { Budget, ExpensePage, ExpenseSummary, ImportRow, Category, Expense, ExpenseInput, Family, FamilyInvite, FamilyMember, PendingInvite, RecurringExpense, RecurringExpenseInput, SheetSyncConfig, User } from './types';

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
  user?: User;
  families?: Family[];
}

export const api = {
  getAuthStatus: () => request<AuthStatus>('/api/auth/status'),
  signup: (email: string, password: string) =>
    request<{ user: User; families: Family[] }>('/api/auth/signup', { method: 'POST', body: JSON.stringify({ email, password }) }),
  signin: (email: string, password: string) =>
    request<{ user: User; families: Family[] }>('/api/auth/signin', { method: 'POST', body: JSON.stringify({ email, password }) }),
  logout: () => request<{ ok: true }>('/api/auth/logout', { method: 'POST' }),

  getFamilies: () => request<Family[]>('/api/families'),
  createFamily: (name: string) =>
    request<Family>('/api/families', { method: 'POST', body: JSON.stringify({ name }) }),

  getMembers: (familyId: number) => request<FamilyMember[]>(`/api/families/${familyId}/members`),
  updateMemberRole: (familyId: number, userId: number, role: 'owner' | 'member') =>
    request<{ ok: true }>(`/api/families/${familyId}/members/${userId}`, { method: 'PATCH', body: JSON.stringify({ role }) }),
  removeMember: (familyId: number, userId: number) =>
    request<void>(`/api/families/${familyId}/members/${userId}`, { method: 'DELETE' }),

  getInvites: (familyId: number) => request<FamilyInvite[]>(`/api/families/${familyId}/invites`),
  createInvite: (familyId: number, email: string, role: 'owner' | 'member') =>
    request<FamilyInvite>(`/api/families/${familyId}/invites`, { method: 'POST', body: JSON.stringify({ email: email || undefined, role }) }),
  deleteInvite: (familyId: number, inviteId: number) =>
    request<void>(`/api/families/${familyId}/invites/${inviteId}`, { method: 'DELETE' }),

  getPendingInvites: () => request<PendingInvite[]>('/api/invites/pending'),
  acceptInvite: (code: string) =>
    request<{ id: number; name: string; role: 'owner' | 'member' }>('/api/invites/accept', { method: 'POST', body: JSON.stringify({ code }) }),

  getCategories: (familyId: number) => request<Category[]>(`/api/families/${familyId}/categories`),
  createCategory: (familyId: number, name: string, color: string) =>
    request<Category>(`/api/families/${familyId}/categories`, { method: 'POST', body: JSON.stringify({ name, color }) }),
  updateCategoryColor: (familyId: number, id: number, color: string) =>
    request<Category>(`/api/families/${familyId}/categories/${id}`, { method: 'PATCH', body: JSON.stringify({ color }) }),
  deleteCategory: (familyId: number, id: number) => request<void>(`/api/families/${familyId}/categories/${id}`, { method: 'DELETE' }),

  getExpenses: (familyId: number, filters: Record<string, string> = {}, signal?: AbortSignal) =>
    request<ExpensePage>(`/api/families/${familyId}/expenses?${new URLSearchParams(filters)}`, { signal }),
  getExpenseSummary: (familyId: number, filters: Record<string, string> = {}, signal?: AbortSignal) =>
    request<ExpenseSummary[]>(`/api/families/${familyId}/expenses/summary?${new URLSearchParams(filters)}`, { signal }),
  createExpense: (familyId: number, input: ExpenseInput, idempotencyKey?: string) =>
    request<Expense>(`/api/families/${familyId}/expenses`, { method: 'POST', headers: { 'Content-Type': 'application/json', ...(idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : {}) }, body: JSON.stringify(input) }),
  updateExpense: (familyId: number, id: number, input: ExpenseInput) =>
    request<Expense>(`/api/families/${familyId}/expenses/${id}`, { method: 'PUT', body: JSON.stringify(input) }),
  deleteExpense: (familyId: number, id: number) => request<void>(`/api/families/${familyId}/expenses/${id}`, { method: 'DELETE' }),

  getRecurring: (familyId: number) => request<RecurringExpense[]>(`/api/families/${familyId}/recurring`),
  createRecurring: (familyId: number, input: RecurringExpenseInput) =>
    request<RecurringExpense>(`/api/families/${familyId}/recurring`, { method: 'POST', body: JSON.stringify(input) }),
  updateRecurring: (familyId: number, id: number, input: Partial<RecurringExpenseInput> & { active?: boolean; version: number }) =>
    request<RecurringExpense>(`/api/families/${familyId}/recurring/${id}`, { method: 'PUT', body: JSON.stringify(input) }),
  deleteRecurring: (familyId: number, id: number) => request<void>(`/api/families/${familyId}/recurring/${id}`, { method: 'DELETE' }),

  getBudgets: (familyId: number) => request<Budget[]>(`/api/families/${familyId}/budgets`),
  setBudget: (familyId: number, category_id: number, monthly_limit: number) =>
    request<Budget>(`/api/families/${familyId}/budgets`, { method: 'POST', body: JSON.stringify({ category_id, monthly_limit }) }),
  deleteBudget: (familyId: number, id: number) => request<void>(`/api/families/${familyId}/budgets/${id}`, { method: 'DELETE' }),

  getImports: (familyId: number) => request<ImportRow[]>(`/api/families/${familyId}/sheet-sync/imports`),
  retryImport: (familyId: number, id: number, input: ExpenseInput) =>
    request<{ imported: number }>(`/api/families/${familyId}/sheet-sync/imports/${id}/retry`, { method: 'POST', body: JSON.stringify(input) }),
  getSheetSync: (familyId: number) => request<SheetSyncConfig | null>(`/api/families/${familyId}/sheet-sync`),
  saveSheetSync: (familyId: number, sheet_url: string, sheet_range?: string) =>
    request<SheetSyncConfig>(`/api/families/${familyId}/sheet-sync`, {
      method: 'PUT',
      body: JSON.stringify({ sheet_url, sheet_range }),
    }),
  deleteSheetSync: (familyId: number) => request<void>(`/api/families/${familyId}/sheet-sync`, { method: 'DELETE' }),
  syncSheetNow: (familyId: number) => request<{ imported: number; rejected: number }>(`/api/families/${familyId}/sheet-sync/sync`, { method: 'POST' }),
};
