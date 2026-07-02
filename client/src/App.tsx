import { useEffect, useMemo, useState } from 'react';
import { api } from './api';
import type { Budget, Category, Expense, ExpenseInput, RecurringExpense, RecurringExpenseInput } from './types';
import { ExpenseForm } from './components/ExpenseForm';
import { ExpenseList } from './components/ExpenseList';
import { CategoryPieChart } from './components/CategoryPieChart';
import { MonthlyTrendChart } from './components/MonthlyTrendChart';
import { TopCategories } from './components/TopCategories';
import { SpendingTrends } from './components/SpendingTrends';
import { RecurringExpenses } from './components/RecurringExpenses';
import { Budgets } from './components/Budgets';
import { Login } from './components/Login';
import { Filters, type PeriodType } from './components/Filters';
import { formatCurrency, formatPeriodLabel } from './lib/format';

type Tab = 'add' | 'charts' | 'expenses' | 'recurring' | 'budgets';

const TABS: { id: Tab; label: string }[] = [
  { id: 'add', label: 'Add Expense' },
  { id: 'charts', label: 'Charts' },
  { id: 'expenses', label: 'All Expenses' },
  { id: 'recurring', label: 'Recurring' },
  { id: 'budgets', label: 'Budgets' },
];

export default function App() {
  const [authRequired, setAuthRequired] = useState(false);
  const [authenticated, setAuthenticated] = useState(false);
  const [checkingAuth, setCheckingAuth] = useState(true);

  const [activeTab, setActiveTab] = useState<Tab>('add');
  const [categories, setCategories] = useState<Category[]>([]);
  const [expenses, setExpenses] = useState<Expense[]>([]);
  const [recurring, setRecurring] = useState<RecurringExpense[]>([]);
  const [budgets, setBudgets] = useState<Budget[]>([]);
  const [editingExpense, setEditingExpense] = useState<Expense | null>(null);
  const [categoryFilter, setCategoryFilter] = useState<number | null>(null);
  const [periodType, setPeriodType] = useState<PeriodType>('day');
  const [periodValue, setPeriodValue] = useState(() => new Date().toISOString().slice(0, 10));
  const [searchQuery, setSearchQuery] = useState('');
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [theme, setTheme] = useState<'dark' | 'light'>(() => {
    const stored = localStorage.getItem('theme') as 'dark' | 'light' | null;
    return stored || 'dark';
  });

  const loadCategories = async () => setCategories(await api.getCategories());
  const loadExpenses = async () => setExpenses(await api.getExpenses());
  const loadRecurring = async () => setRecurring(await api.getRecurring());
  const loadBudgets = async () => setBudgets(await api.getBudgets());

  const loadData = async () => {
    setLoading(true);
    try {
      await Promise.all([loadCategories(), loadExpenses(), loadRecurring(), loadBudgets()]);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to load data');
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    document.documentElement.setAttribute('data-theme', theme);
    localStorage.setItem('theme', theme);
  }, [theme]);

  useEffect(() => {
    (async () => {
      const status = await api.getAuthStatus();
      setAuthRequired(status.required);
      setAuthenticated(status.authenticated);
      setCheckingAuth(false);
      if (status.authenticated) await loadData();
    })();
  }, []);

  const availableYears = useMemo(() => {
    const years = new Set(expenses.map((e) => Number(e.date.slice(0, 4))));
    years.add(new Date().getFullYear());
    return [...years].sort((a, b) => b - a);
  }, [expenses]);

  const periodFilteredExpenses = useMemo(
    () =>
      expenses.filter((e) => {
        if (periodType === 'all' || !periodValue) return true;
        if (periodType === 'day') return e.date === periodValue;
        return e.date.startsWith(periodValue);
      }),
    [expenses, periodType, periodValue]
  );

  const categoryFilteredExpenses = useMemo(
    () => expenses.filter((e) => !categoryFilter || e.category_id === categoryFilter),
    [expenses, categoryFilter]
  );

  const fullyFilteredExpenses = useMemo(
    () =>
      periodFilteredExpenses
        .filter((e) => !categoryFilter || e.category_id === categoryFilter)
        .filter((e) => {
          if (!searchQuery.trim()) return true;
          const query = searchQuery.toLowerCase();
          return e.description.toLowerCase().includes(query) || (e.notes && e.notes.toLowerCase().includes(query));
        }),
    [periodFilteredExpenses, categoryFilter, searchQuery]
  );

  const periodLabel = formatPeriodLabel(periodType, periodValue);
  const periodTotal = periodFilteredExpenses.reduce((sum, e) => sum + e.amount, 0);
  const categoryPeriodTotal = fullyFilteredExpenses.reduce((sum, e) => sum + e.amount, 0);

  const handleSubmit = async (input: ExpenseInput) => {
    if (editingExpense) {
      await api.updateExpense(editingExpense.id, input);
      setEditingExpense(null);
      setActiveTab('expenses');
    } else {
      await api.createExpense(input);
    }
    await Promise.all([loadExpenses(), loadBudgets()]);
  };

  const handleEditClick = (expense: Expense) => {
    setEditingExpense(expense);
    setActiveTab('add');
  };

  const handleDelete = async (id: number) => {
    if (!confirm('Delete this expense?')) return;
    await api.deleteExpense(id);
    if (editingExpense?.id === id) setEditingExpense(null);
    await Promise.all([loadExpenses(), loadBudgets()]);
  };

  const handleCreateRecurring = async (input: RecurringExpenseInput) => {
    await api.createRecurring(input);
    // loadExpenses() triggers server-side processing of any now-due rule, so it
    // must resolve before loadRecurring() re-fetches last_generated_date.
    await loadExpenses();
    await Promise.all([loadRecurring(), loadBudgets()]);
  };

  const handleToggleRecurringActive = async (rule: RecurringExpense) => {
    await api.updateRecurring(rule.id, { active: !rule.active });
    await loadExpenses();
    await Promise.all([loadRecurring(), loadBudgets()]);
  };

  const handleDeleteRecurring = async (id: number) => {
    if (!confirm('Delete this recurring expense?')) return;
    await api.deleteRecurring(id);
    await loadRecurring();
  };

  const handleSetBudget = async (categoryId: number, monthlyLimit: number) => {
    await api.setBudget(categoryId, monthlyLimit);
    await loadBudgets();
  };

  const handleDeleteBudget = async (id: number) => {
    if (!confirm('Remove this budget?')) return;
    await api.deleteBudget(id);
    await loadBudgets();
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
        <div className="header-actions">
          <button
            type="button"
            className="theme-toggle secondary"
            onClick={() => setTheme(theme === 'dark' ? 'light' : 'dark')}
            title={`Switch to ${theme === 'dark' ? 'light' : 'dark'} theme`}
          >
            {theme === 'dark' ? '☀️' : '🌙'}
          </button>
          {authRequired && (
            <button type="button" className="secondary" onClick={handleLogout}>
              Log out
            </button>
          )}
        </div>
      </header>

      {error && <div className="error banner">{error}</div>}

      <nav className="tabs">
        {TABS.map((tab) => (
          <button
            key={tab.id}
            type="button"
            className={activeTab === tab.id ? 'tab active' : 'tab'}
            onClick={() => setActiveTab(tab.id)}
          >
            {tab.label}
          </button>
        ))}
      </nav>

      <main>
        {activeTab === 'add' && (
          <ExpenseForm
            categories={categories}
            expenses={expenses}
            editingExpense={editingExpense}
            onSubmit={handleSubmit}
            onCancelEdit={() => {
              setEditingExpense(null);
              setActiveTab('expenses');
            }}
          />
        )}

        {(activeTab === 'charts' || activeTab === 'expenses') && (
          <Filters
            categories={categories}
            categoryFilter={categoryFilter}
            onCategoryFilterChange={setCategoryFilter}
            periodType={periodType}
            periodValue={periodValue}
            onPeriodChange={(type, value) => {
              setPeriodType(type);
              setPeriodValue(value);
            }}
            availableYears={availableYears}
            searchQuery={searchQuery}
            onSearchChange={setSearchQuery}
          />
        )}

        {activeTab === 'charts' &&
          (loading ? (
            <p>Loading...</p>
          ) : (
            <section className="charts">
              <SpendingTrends expenses={categoryFilteredExpenses} />
              <div className="chart-card">
                <h2>Spending by Category{periodLabel}</h2>
                <p className="chart-total">
                  Total: <strong>{formatCurrency(periodTotal)}</strong>
                </p>
                <CategoryPieChart expenses={periodFilteredExpenses} />
              </div>
              <div className="chart-card">
                <h2>
                  Monthly Trend
                  {categoryFilter ? ` — ${categories.find((c) => c.id === categoryFilter)?.name}` : ''}
                  {periodLabel}
                </h2>
                <p className="chart-total">
                  Total: <strong>{formatCurrency(categoryPeriodTotal)}</strong>
                </p>
                <MonthlyTrendChart expenses={fullyFilteredExpenses} />
              </div>
              <TopCategories expenses={periodFilteredExpenses} />
            </section>
          ))}

        {activeTab === 'expenses' &&
          (loading ? (
            <p>Loading...</p>
          ) : (
            <ExpenseList expenses={fullyFilteredExpenses} onEdit={handleEditClick} onDelete={handleDelete} />
          ))}

        {activeTab === 'recurring' &&
          (loading ? (
            <p>Loading...</p>
          ) : (
            <RecurringExpenses
              categories={categories}
              recurring={recurring}
              onCreate={handleCreateRecurring}
              onToggleActive={handleToggleRecurringActive}
              onDelete={handleDeleteRecurring}
            />
          ))}

        {activeTab === 'budgets' &&
          (loading ? (
            <p>Loading...</p>
          ) : (
            <Budgets
              categories={categories}
              budgets={budgets}
              onSetBudget={handleSetBudget}
              onDeleteBudget={handleDeleteBudget}
            />
          ))}
      </main>
    </div>
  );
}
