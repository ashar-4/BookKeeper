import { useEffect, useMemo, useState } from 'react';
import { api } from './api';
import type { Category, Expense, ExpenseInput } from './types';
import { ExpenseForm } from './components/ExpenseForm';
import { ExpenseList } from './components/ExpenseList';
import { CategoryPieChart } from './components/CategoryPieChart';
import { MonthlyTrendChart } from './components/MonthlyTrendChart';
import { Login } from './components/Login';

export default function App() {
  const [authRequired, setAuthRequired] = useState(false);
  const [authenticated, setAuthenticated] = useState(false);
  const [checkingAuth, setCheckingAuth] = useState(true);

  const [categories, setCategories] = useState<Category[]>([]);
  const [expenses, setExpenses] = useState<Expense[]>([]);
  const [editingExpense, setEditingExpense] = useState<Expense | null>(null);
  const [categoryFilter, setCategoryFilter] = useState<number | null>(null);
  const [monthFilter, setMonthFilter] = useState<string>('');
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const loadCategories = async () => setCategories(await api.getCategories());
  const loadExpenses = async () => setExpenses(await api.getExpenses());

  const loadData = async () => {
    setLoading(true);
    try {
      await Promise.all([loadCategories(), loadExpenses()]);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to load data');
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    (async () => {
      const status = await api.getAuthStatus();
      setAuthRequired(status.required);
      setAuthenticated(status.authenticated);
      setCheckingAuth(false);
      if (status.authenticated) await loadData();
    })();
  }, []);

  const filteredExpenses = useMemo(
    () =>
      expenses.filter(
        (e) =>
          (!categoryFilter || e.category_id === categoryFilter) &&
          (!monthFilter || e.date.startsWith(monthFilter))
      ),
    [expenses, categoryFilter, monthFilter]
  );

  const monthScopedExpenses = useMemo(
    () => expenses.filter((e) => !monthFilter || e.date.startsWith(monthFilter)),
    [expenses, monthFilter]
  );

  const categoryScopedExpenses = useMemo(
    () => expenses.filter((e) => !categoryFilter || e.category_id === categoryFilter),
    [expenses, categoryFilter]
  );

  const handleSubmit = async (input: ExpenseInput) => {
    if (editingExpense) {
      await api.updateExpense(editingExpense.id, input);
      setEditingExpense(null);
    } else {
      await api.createExpense(input);
    }
    await loadExpenses();
  };

  const handleDelete = async (id: number) => {
    if (!confirm('Delete this expense?')) return;
    await api.deleteExpense(id);
    if (editingExpense?.id === id) setEditingExpense(null);
    await loadExpenses();
  };

  if (checkingAuth) return null;

  if (authRequired && !authenticated) {
    return (
      <Login
        onSuccess={async () => {
          setAuthenticated(true);
          await loadData();
        }}
      />
    );
  }

  const handleLogout = async () => {
    await api.logout();
    setAuthenticated(false);
  };

  return (
    <div className="app">
      <header>
        <h1>Expense Tracker</h1>
        {authRequired && (
          <button type="button" className="secondary" onClick={handleLogout}>
            Log out
          </button>
        )}
      </header>

      {error && <div className="error banner">{error}</div>}

      <main>
        <ExpenseForm
          categories={categories}
          editingExpense={editingExpense}
          onSubmit={handleSubmit}
          onCancelEdit={() => setEditingExpense(null)}
        />

        <section className="filters">
          <label>
            Category
            <select
              value={categoryFilter ?? ''}
              onChange={(e) => setCategoryFilter(e.target.value ? Number(e.target.value) : null)}
            >
              <option value="">All</option>
              {categories.map((c) => (
                <option key={c.id} value={c.id}>
                  {c.name}
                </option>
              ))}
            </select>
          </label>
          <label>
            Month
            <input
              type="month"
              value={monthFilter}
              onChange={(e) => setMonthFilter(e.target.value)}
            />
          </label>
          {(categoryFilter || monthFilter) && (
            <button
              type="button"
              className="secondary"
              onClick={() => {
                setCategoryFilter(null);
                setMonthFilter('');
              }}
            >
              Clear filters
            </button>
          )}
        </section>

        {!loading && (
          <section className="charts">
            <div className="chart-card">
              <h2>Spending by Category{monthFilter ? ` (${monthFilter})` : ''}</h2>
              <CategoryPieChart expenses={monthScopedExpenses} />
            </div>
            <div className="chart-card">
              <h2>Monthly Trend{categoryFilter ? ` — ${categories.find((c) => c.id === categoryFilter)?.name}` : ''}</h2>
              <MonthlyTrendChart expenses={categoryScopedExpenses} />
            </div>
          </section>
        )}

        {loading ? (
          <p>Loading...</p>
        ) : (
          <ExpenseList expenses={filteredExpenses} onEdit={setEditingExpense} onDelete={handleDelete} />
        )}
      </main>
    </div>
  );
}
