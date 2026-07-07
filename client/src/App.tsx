import { useEffect, useMemo, useState } from 'react';
import { api } from './api';
import type { Budget, Category, Expense, ExpenseInput, Family, RecurringExpense, RecurringExpenseInput, User } from './types';
import { ExpenseForm } from './components/ExpenseForm';
import { ExpenseList } from './components/ExpenseList';
import { CategoryPieChart } from './components/CategoryPieChart';
import { MonthlyTrendChart } from './components/MonthlyTrendChart';
import { TopCategories } from './components/TopCategories';
import { SpendingTrends } from './components/SpendingTrends';
import { RecurringExpenses } from './components/RecurringExpenses';
import { Budgets } from './components/Budgets';
import { Categories } from './components/Categories';
import { Signup } from './components/Signup';
import { Signin } from './components/Signin';
import { FamilySelector } from './components/FamilySelector';
import { FamilyMembers } from './components/FamilyMembers';
import { Filters, type PeriodType } from './components/Filters';
import { formatCurrency, formatPeriodLabel } from './lib/format';

type Tab = 'add' | 'charts' | 'expenses' | 'recurring' | 'budgets' | 'categories' | 'members';

const TABS: { id: Tab; label: string }[] = [
  { id: 'add', label: 'Add Expense' },
  { id: 'charts', label: 'Charts' },
  { id: 'expenses', label: 'All Expenses' },
  { id: 'recurring', label: 'Recurring' },
  { id: 'budgets', label: 'Budgets' },
  { id: 'categories', label: 'Categories' },
  { id: 'members', label: 'Members' },
];

export default function App() {
  const [authenticated, setAuthenticated] = useState(false);
  const [checkingAuth, setCheckingAuth] = useState(true);
  const [user, setUser] = useState<User | null>(null);
  const [families, setFamilies] = useState<Family[]>([]);
  const [selectedFamily, setSelectedFamily] = useState<Family | null>(null);
  const [signinMode, setSigninMode] = useState(true);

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

  const loadCategories = async () => {
    if (!selectedFamily) return;
    setCategories(await api.getCategories(selectedFamily.id));
  };
  const loadExpenses = async () => {
    if (!selectedFamily) return;
    setExpenses(await api.getExpenses(selectedFamily.id));
  };
  const loadRecurring = async () => {
    if (!selectedFamily) return;
    setRecurring(await api.getRecurring(selectedFamily.id));
  };
  const loadBudgets = async () => {
    if (!selectedFamily) return;
    setBudgets(await api.getBudgets(selectedFamily.id));
  };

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
      if (status.authenticated && status.user && status.families) {
        setUser(status.user);
        setFamilies(status.families);
        setAuthenticated(true);
        if (status.families.length === 1) {
          setSelectedFamily(status.families[0]);
        }
      }
      setCheckingAuth(false);
    })();
  }, []);

  useEffect(() => {
    if (authenticated && selectedFamily) {
      loadData();
    }
  }, [authenticated, selectedFamily]);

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
    if (!selectedFamily) return;
    if (editingExpense) {
      await api.updateExpense(selectedFamily.id, editingExpense.id, input);
      setEditingExpense(null);
      setActiveTab('expenses');
    } else {
      await api.createExpense(selectedFamily.id, input);
    }
    await Promise.all([loadExpenses(), loadBudgets()]);
  };

  const handleEditClick = (expense: Expense) => {
    setEditingExpense(expense);
    setActiveTab('add');
  };

  const handleDelete = async (id: number) => {
    if (!selectedFamily) return;
    if (!confirm('Delete this expense?')) return;
    await api.deleteExpense(selectedFamily.id, id);
    if (editingExpense?.id === id) setEditingExpense(null);
    await Promise.all([loadExpenses(), loadBudgets()]);
  };

  const handleCreateRecurring = async (input: RecurringExpenseInput) => {
    if (!selectedFamily) return;
    await api.createRecurring(selectedFamily.id, input);
    // loadExpenses() triggers server-side processing of any now-due rule, so it
    // must resolve before loadRecurring() re-fetches last_generated_date.
    await loadExpenses();
    await Promise.all([loadRecurring(), loadBudgets()]);
  };

  const handleToggleRecurringActive = async (rule: RecurringExpense) => {
    if (!selectedFamily) return;
    await api.updateRecurring(selectedFamily.id, rule.id, { active: !rule.active });
    await loadExpenses();
    await Promise.all([loadRecurring(), loadBudgets()]);
  };

  const handleDeleteRecurring = async (id: number) => {
    if (!selectedFamily) return;
    if (!confirm('Delete this recurring expense?')) return;
    await api.deleteRecurring(selectedFamily.id, id);
    await loadRecurring();
  };

  const handleSetBudget = async (categoryId: number, monthlyLimit: number) => {
    if (!selectedFamily) return;
    await api.setBudget(selectedFamily.id, categoryId, monthlyLimit);
    await loadBudgets();
  };

  const handleDeleteBudget = async (id: number) => {
    if (!selectedFamily) return;
    if (!confirm('Remove this budget?')) return;
    await api.deleteBudget(selectedFamily.id, id);
    await loadBudgets();
  };

  const handleCreateCategory = async (name: string, color: string) => {
    if (!selectedFamily) return;
    await api.createCategory(selectedFamily.id, name, color);
    await loadCategories();
  };

  const handleDeleteCategory = async (id: number) => {
    if (!selectedFamily) return;
    await api.deleteCategory(selectedFamily.id, id);
    await Promise.all([loadCategories(), loadBudgets()]);
  };

  const handleUpdateCategoryColor = async (id: number, color: string) => {
    if (!selectedFamily) return;
    const previous = categories;
    // Update immediately so the swatch reflects the pick without waiting on
    // the network, then roll back and surface the error if the save fails —
    // previously a failed save was silently swallowed and only became
    // visible once you navigated away and the stale server color reloaded.
    setCategories((prev) => prev.map((c) => (c.id === id ? { ...c, color } : c)));
    try {
      await api.updateCategoryColor(selectedFamily.id, id, color);
    } catch (err) {
      setCategories(previous);
      alert(err instanceof Error ? err.message : 'Failed to update category color');
    }
  };

  if (checkingAuth) return null;

  if (!authenticated) {
    const handleAuthSuccess = (result: { user: User; families: Family[] }) => {
      setUser(result.user);
      setFamilies(result.families);
      setAuthenticated(true);
      if (result.families.length === 1) {
        setSelectedFamily(result.families[0]);
      }
    };
    return signinMode ? (
      <Signin onSuccess={handleAuthSuccess} onToggleMode={() => setSigninMode(false)} />
    ) : (
      <Signup onSuccess={handleAuthSuccess} onToggleMode={() => setSigninMode(true)} />
    );
  }

  if (!selectedFamily) {
    return (
      <FamilySelector
        families={families}
        onSelect={setSelectedFamily}
        onCreated={(family) => {
          setFamilies((prev) => [family, ...prev]);
          setSelectedFamily(family);
        }}
        onJoined={(family) => {
          setFamilies((prev) => [family, ...prev.filter((f) => f.id !== family.id)]);
          setSelectedFamily(family);
        }}
        onLogout={() => {
          setAuthenticated(false);
          setUser(null);
          setFamilies([]);
          setSelectedFamily(null);
        }}
      />
    );
  }

  const handleLogout = async () => {
    await api.logout();
    setAuthenticated(false);
    setUser(null);
    setFamilies([]);
    setSelectedFamily(null);
  };

  return (
    <div className="app">
      <header>
        <div>
          <h1>Expense Tracker</h1>
          {selectedFamily && <p className="family-name">{selectedFamily.name}</p>}
          {user && <p className="account-email">{user.email}</p>}
        </div>
        <div className="header-actions">
          <button
            type="button"
            className="secondary"
            onClick={() => setSelectedFamily(null)}
          >
            Families
          </button>
          <button
            type="button"
            className="theme-toggle secondary"
            onClick={() => setTheme(theme === 'dark' ? 'light' : 'dark')}
            title={`Switch to ${theme === 'dark' ? 'light' : 'dark'} theme`}
          >
            {theme === 'dark' ? '☀️' : '🌙'}
          </button>
          <button type="button" className="secondary" onClick={handleLogout}>
            Log out
          </button>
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

        {activeTab === 'categories' && (
          <Categories
            categories={categories}
            onCreate={handleCreateCategory}
            onUpdateColor={handleUpdateCategoryColor}
            onDelete={handleDeleteCategory}
          />
        )}

        {activeTab === 'members' && user && (
          <FamilyMembers family={selectedFamily} currentUserId={user.id} />
        )}
      </main>
    </div>
  );
}
