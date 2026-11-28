import { lazy, Suspense, useEffect, useMemo, useRef, useState } from 'react';
import { api } from './api';
import type { Budget, Category, Expense, ExpenseInput, Family, ExpensePage, ExpenseSummary, RecurringExpense, RecurringExpenseInput, User } from './types';
import { ExpenseForm } from './components/ExpenseForm';
import { ExpenseList } from './components/ExpenseList';
import { TopCategories } from './components/TopCategories';
import { SpendingTrends } from './components/SpendingTrends';
import { RecurringExpenses } from './components/RecurringExpenses';
import { Budgets } from './components/Budgets';
import { Signup } from './components/Signup';
import { Signin } from './components/Signin';
import { FamilySelector } from './components/FamilySelector';
import { FamilyMembers } from './components/FamilyMembers';
import { GoogleSheetSync } from './components/GoogleSheetSync';
import { Filters, type PeriodType } from './components/Filters';
import { formatCurrency, formatPeriodLabel } from './lib/format';
import { cn } from './lib/utils';
import { ChevronsUpDown, LogOut, Moon, Sun } from 'lucide-react';
import { Button } from './components/ui/button';
import { Card, CardContent, CardHeader } from './components/ui/card';
import { RoleBadge } from './components/ui/badge';
import { Alert } from './components/ui/alert';
import { Loading, LogoMark } from './components/ui/misc';

const CategoryPieChart = lazy(() => import('./components/CategoryPieChart').then(module => ({ default: module.CategoryPieChart })));
const MonthlyTrendChart = lazy(() => import('./components/MonthlyTrendChart').then(module => ({ default: module.MonthlyTrendChart })));

type Tab = 'add' | 'charts' | 'expenses' | 'recurring' | 'budgets' | 'sheetSync' | 'members';

const TABS: { id: Tab; label: string }[] = [
  { id: 'add', label: 'Add Expense' },
  { id: 'charts', label: 'Charts' },
  { id: 'expenses', label: 'All Expenses' },
  { id: 'recurring', label: 'Recurring' },
  { id: 'budgets', label: 'Budgets' },
  { id: 'sheetSync', label: 'Sheet Sync' },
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
  const [page, setPage] = useState<ExpensePage | null>(null);
  const [summary, setSummary] = useState<ExpenseSummary[]>([]);
  const [trendSummary, setTrendSummary] = useState<ExpenseSummary[]>([]);
  const [loadingMore, setLoadingMore] = useState(false);
  const context = useRef('');
  const loadGeneration = useRef(0);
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

  const filters = useMemo(() => {
    const result: Record<string, string> = {};
    if (categoryFilter) result.category_id = String(categoryFilter);
    if (searchQuery.trim()) result.q = searchQuery.trim();
    if (periodType !== 'all' && periodValue) {
      const start = periodType === 'day' ? periodValue : periodType === 'month' ? `${periodValue}-01` : `${periodValue}-01-01`;
      const end = new Date(`${start}T00:00:00Z`);
      if (periodType === 'day') end.setUTCDate(end.getUTCDate() + 1);
      else if (periodType === 'month') end.setUTCMonth(end.getUTCMonth() + 1);
      else end.setUTCFullYear(end.getUTCFullYear() + 1);
      result.from = start; result.to = end.toISOString().slice(0, 10);
    }
    return result;
  }, [categoryFilter, searchQuery, periodType, periodValue]);
  const now = new Date();
  // The summary endpoint's upper date bound is exclusive. Include all of today in local time.
  const trendEnd = new Date(Date.UTC(now.getFullYear(), now.getMonth(), now.getDate() + 1)).toISOString().slice(0, 10);
  const contextKey = JSON.stringify([selectedFamily?.id, filters, trendEnd]);
  context.current = contextKey;

  const loadData = async (signal?: AbortSignal) => {
    if (!selectedFamily) return;
    const key = contextKey, generation = ++loadGeneration.current;
    setLoading(true); setError(null);
    try {
      const [cats, result, rules, limits, totals, trends] = await Promise.all([
        api.getCategories(selectedFamily.id), api.getExpenses(selectedFamily.id, filters, signal),
        api.getRecurring(selectedFamily.id), api.getBudgets(selectedFamily.id),
        api.getExpenseSummary(selectedFamily.id, filters, signal),
        api.getExpenseSummary(selectedFamily.id, { to: trendEnd }, signal),
      ]);
      if (context.current !== key || generation !== loadGeneration.current || signal?.aborted) return;
      setCategories(cats); setExpenses(result.items); setPage(result);
      setRecurring(rules); setBudgets(limits); setSummary(totals); setTrendSummary(trends);
    } catch (err) {
      if (context.current === key && generation === loadGeneration.current && !signal?.aborted) setError(err instanceof Error ? err.message : 'Failed to load data');
    } finally {
      if (context.current === key && generation === loadGeneration.current && !signal?.aborted) setLoading(false);
    }
  };
  const loadMore = async () => {
    if (!selectedFamily || !page?.nextCursor || loadingMore) return;
    const key = contextKey, generation = loadGeneration.current;
    setLoadingMore(true);
    try {
      const next = await api.getExpenses(selectedFamily.id, { ...filters, cursor: page.nextCursor });
      if (context.current !== key || generation !== loadGeneration.current) return;
      setExpenses(previous => [...previous, ...next.items.filter(item => !previous.some(old => old.id === item.id))]);
      setPage(next);
    } catch (err) {
      if (context.current === key) setError(err instanceof Error ? err.message : 'Failed to load expenses');
    } finally { setLoadingMore(false); }
  };

  useEffect(() => {
    document.documentElement.setAttribute('data-theme', theme);
    localStorage.setItem('theme', theme);
  }, [theme]);

  useEffect(() => {
    (async () => {
      try {
      const status = await api.getAuthStatus();
      if (status.authenticated && status.user && status.families) {
        setUser(status.user);
        setFamilies(status.families);
        setAuthenticated(true);
        if (status.families.length === 1) {
          setSelectedFamily(status.families[0]);
        }
      }
      } catch (err) { setError(err instanceof Error ? err.message : 'Failed to check authentication'); }
      finally { setCheckingAuth(false); }
    })();
  }, []);

  useEffect(() => {
    setEditingExpense(null); setCategoryFilter(null); setSearchQuery(''); setLoading(true); setExpenses([]); setPage(null);
    setCategories([]); setRecurring([]); setBudgets([]); setSummary([]); setTrendSummary([]);
  }, [selectedFamily?.id]);
  useEffect(() => {
    const controller = new AbortController();
    const timer = setTimeout(() => { if (authenticated && selectedFamily) void loadData(controller.signal); }, 150);
    return () => { clearTimeout(timer); controller.abort(); };
  }, [authenticated, contextKey]);

  const availableYears = page?.years.length ? page.years : [new Date().getFullYear()];
  const periodFilteredExpenses = summary;
  const fullyFilteredExpenses = summary;

  const periodLabel = formatPeriodLabel(periodType, periodValue);
  const periodTotal = periodFilteredExpenses.reduce((sum, e) => sum + e.amount, 0);
  const categoryPeriodTotal = fullyFilteredExpenses.reduce((sum, e) => sum + e.amount, 0);

  const handleSubmit = async (input: ExpenseInput, idempotencyKey?: string) => {
    if (!selectedFamily) return;
    if (editingExpense) {
      await api.updateExpense(selectedFamily.id, editingExpense.id, { ...input, version: editingExpense.version });
      setEditingExpense(null);
      setActiveTab('expenses');
    } else {
      await api.createExpense(selectedFamily.id, input, idempotencyKey);
    }
    await loadData();
  };

  const handleEditClick = (expense: Expense) => {
    setEditingExpense(expense);
    setActiveTab('add');
  };

  const reportMutationError = async (action: () => Promise<void>) => {
    try { await action(); } catch (err) { setError(err instanceof Error ? err.message : 'Operation failed'); }
  };
  const handleDelete = async (id: number) => {
    if (!selectedFamily) return;
    if (!confirm('Delete this expense?')) return;
    await api.deleteExpense(selectedFamily.id, id);
    if (editingExpense?.id === id) setEditingExpense(null);
    await loadData();
  };

  const handleCreateRecurring = async (input: RecurringExpenseInput) => {
    if (!selectedFamily) return;
    await api.createRecurring(selectedFamily.id, input);
    await loadData();
  };

  const handleToggleRecurringActive = async (rule: RecurringExpense) => {
    if (!selectedFamily) return;
    await api.updateRecurring(selectedFamily.id, rule.id, { active: !rule.active, version: rule.version });
    await loadData();
  };

  const handleDeleteRecurring = async (id: number) => {
    if (!selectedFamily) return;
    if (!confirm('Delete this recurring expense?')) return;
    await api.deleteRecurring(selectedFamily.id, id);
    await loadData();
  };

  const handleSetBudget = async (categoryId: number, monthlyLimit: number) => {
    if (!selectedFamily) return;
    await api.setBudget(selectedFamily.id, categoryId, monthlyLimit);
    await loadData();
  };

  const handleDeleteBudget = async (id: number) => {
    if (!selectedFamily) return;
    if (!confirm('Remove this budget?')) return;
    await api.deleteBudget(selectedFamily.id, id);
    await loadData();
  };

  const handleCreateCategory = async (name: string, color: string) => {
    if (!selectedFamily) return;
    await api.createCategory(selectedFamily.id, name, color);
    await loadData();
  };

  const handleDeleteCategory = async (id: number) => {
    if (!selectedFamily) return;
    if (!confirm('Delete this category? Expenses using it will become uncategorized.')) return;
    await api.deleteCategory(selectedFamily.id, id);
    await loadData();
  };

  const handleUpdateCategoryColor = async (id: number, color: string) => {
    if (!selectedFamily) return;
    await api.updateCategoryColor(selectedFamily.id, id, color);
    await loadData();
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

  const loadingView = <Loading />;

  return (
    <div className="min-h-dvh">
      <header className="sticky top-0 z-20 border-b border-border bg-background/75 backdrop-blur-xl backdrop-saturate-150">
        <div className="mx-auto flex h-14 max-w-5xl items-center justify-between gap-3 px-4 sm:px-6">
          <div className="flex min-w-0 items-center gap-2.5">
            <LogoMark />
            <span className="hidden text-sm font-semibold tracking-[-0.01em] sm:inline">Expense Tracker</span>
            <span className="hidden text-subtle-foreground sm:inline" aria-hidden>
              /
            </span>
            <button
              type="button"
              disabled={families.length <= 1}
              onClick={() => setSelectedFamily(null)}
              title={families.length > 1 ? 'Switch family' : undefined}
              className="flex min-w-0 items-center gap-2 rounded-md px-1.5 py-1 text-sm text-foreground transition-colors enabled:cursor-pointer enabled:hover:bg-accent"
            >
              <span className="truncate font-medium">{selectedFamily.name}</span>
              <RoleBadge role={selectedFamily.role} />
              {families.length > 1 && <ChevronsUpDown className="size-3.5 text-muted-foreground" />}
            </button>
          </div>
          <div className="flex items-center gap-1">
            <Button
              variant="ghost"
              size="icon"
              onClick={() => setTheme(theme === 'dark' ? 'light' : 'dark')}
              title={`Switch to ${theme === 'dark' ? 'light' : 'dark'} theme`}
              aria-label="Toggle theme"
            >
              {theme === 'dark' ? <Sun /> : <Moon />}
            </Button>
            <Button variant="ghost" size="sm" onClick={handleLogout}>
              <LogOut />
              <span className="hidden sm:inline">Log out</span>
            </Button>
          </div>
        </div>
        <nav className="mx-auto flex max-w-5xl gap-1 overflow-x-auto px-2.5 [scrollbar-width:none] sm:px-4.5">
          {TABS.map((tab) => {
            const active = activeTab === tab.id;
            return (
              <button
                key={tab.id}
                type="button"
                onClick={() => setActiveTab(tab.id)}
                className={cn(
                  'relative shrink-0 cursor-pointer px-1.5 pt-1 pb-2.5 text-[13px] whitespace-nowrap transition-colors',
                  active ? 'text-foreground' : 'text-muted-foreground hover:text-foreground'
                )}
              >
                <span className={cn('rounded-md px-2 py-1.5 transition-colors', !active && 'hover:bg-accent')}>
                  {tab.label}
                </span>
                {active && <span className="absolute inset-x-1.5 bottom-0 h-px bg-foreground" />}
              </button>
            );
          })}
        </nav>
      </header>

      <main className="mx-auto flex max-w-5xl flex-col gap-5 px-4 pt-6 pb-16 sm:px-6 sm:pt-8">
        {error && <Alert>{error}</Alert>}

        {activeTab === 'add' && (
          (loading ? loadingView : <ExpenseForm
            key={selectedFamily.id}
            categories={categories}
            expenses={expenses}
            editingExpense={editingExpense}
            onSubmit={handleSubmit}
            onCancelEdit={() => {
              setEditingExpense(null);
              setActiveTab('expenses');
            }}
          />)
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
            loadingView
          ) : (
            <Suspense fallback={loadingView}><section className="grid grid-cols-1 gap-5 md:grid-cols-2">
              <SpendingTrends expenses={trendSummary} categoryId={categoryFilter} />
              <Card>
                <CardHeader
                  title={`Spending by Category${periodLabel}`}
                  description={
                    <span className="font-mono text-lg font-medium tracking-tight text-foreground tabular-nums">
                      {formatCurrency(periodTotal)}
                    </span>
                  }
                />
                <CardContent className="pt-2">
                  <CategoryPieChart expenses={periodFilteredExpenses} />
                </CardContent>
              </Card>
              <Card>
                <CardHeader
                  title={
                    <>
                      Monthly Trend
                      {categoryFilter ? ` — ${categories.find((c) => c.id === categoryFilter)?.name}` : ''}
                      {periodLabel}
                    </>
                  }
                  description={
                    <span className="font-mono text-lg font-medium tracking-tight text-foreground tabular-nums">
                      {formatCurrency(categoryPeriodTotal)}
                    </span>
                  }
                />
                <CardContent className="pt-2">
                  <MonthlyTrendChart expenses={fullyFilteredExpenses} />
                </CardContent>
              </Card>
              <TopCategories expenses={periodFilteredExpenses} />
            </section></Suspense>
          ))}

        {activeTab === 'expenses' &&
          (loading ? (
            loadingView
          ) : (
            <ExpenseList expenses={expenses} onEdit={handleEditClick} onDelete={id => reportMutationError(() => handleDelete(id))} totalCount={page?.total || 0} totalAmount={page?.total_amount || 0} onLoadMore={page?.nextCursor ? loadMore : undefined} loadingMore={loadingMore} />
          ))}

        {activeTab === 'recurring' &&
          (loading ? (
            loadingView
          ) : (
            <RecurringExpenses
              categories={categories}
              recurring={recurring}
              onCreate={handleCreateRecurring}
              onToggleActive={rule => reportMutationError(() => handleToggleRecurringActive(rule))}
              onDelete={id => reportMutationError(() => handleDeleteRecurring(id))}
            />
          ))}

        {activeTab === 'budgets' &&
          (loading ? (
            loadingView
          ) : (
            <Budgets
              categories={categories}
              budgets={budgets}
              onSetBudget={handleSetBudget}
              onDeleteBudget={id => reportMutationError(() => handleDeleteBudget(id))}
              onCreateCategory={handleCreateCategory}
              onDeleteCategory={id => reportMutationError(() => handleDeleteCategory(id))}
              onUpdateCategoryColor={(id, color) => reportMutationError(() => handleUpdateCategoryColor(id, color))}
            />
          ))}

        {activeTab === 'sheetSync' && (
          <GoogleSheetSync
            key={selectedFamily.id}
            familyId={selectedFamily.id}
            isOwner={selectedFamily.role === 'owner'}
            onSynced={async () => {
              await loadData();
            }}
          />
        )}

        {activeTab === 'members' && user && (
          <FamilyMembers key={selectedFamily.id} family={selectedFamily} currentUserId={user.id} />
        )}
      </main>
    </div>
  );
}
