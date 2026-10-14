import { useState } from 'react';
import type { Budget, Category } from '../types';
import { Plus, Trash2 } from 'lucide-react';
import { formatCurrency } from '../lib/format';
import { cn } from '../lib/utils';
import { Card, CardContent, CardFooter, CardHeader } from './ui/card';
import { Field } from './ui/field';
import { Input, Select } from './ui/input';
import { Button } from './ui/button';
import { Alert, EmptyState } from './ui/alert';
import { ColorDot } from './ui/badge';
import { SectionTitle } from './ui/misc';

const STATUS_STYLES = {
  ok: { bar: 'bg-success', text: 'text-muted-foreground' },
  warning: { bar: 'bg-warning', text: 'text-warning' },
  over: { bar: 'bg-destructive', text: 'text-destructive' },
} as const;

interface Props {
  categories: Category[];
  budgets: Budget[];
  onSetBudget: (categoryId: number, monthlyLimit: number) => Promise<void>;
  onDeleteBudget: (id: number) => Promise<void>;
  onCreateCategory: (name: string, color: string) => Promise<void>;
  onDeleteCategory: (id: number) => Promise<void>;
  onUpdateCategoryColor: (id: number, color: string) => Promise<void>;
}

const DEFAULT_COLOR = '#6366f1';

export function Budgets({
  categories,
  budgets,
  onSetBudget,
  onDeleteBudget,
  onCreateCategory,
  onDeleteCategory,
  onUpdateCategoryColor,
}: Props) {
  const [categoryId, setCategoryId] = useState<number | ''>('');
  const [limit, setLimit] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  const [newCategoryName, setNewCategoryName] = useState('');
  const [newCategoryColor, setNewCategoryColor] = useState(DEFAULT_COLOR);
  const [categoryError, setCategoryError] = useState<string | null>(null);
  const [creatingCategory, setCreatingCategory] = useState(false);

  const handleCreateCategory = async (e: React.FormEvent) => {
    e.preventDefault();
    setCategoryError(null);
    const name = newCategoryName.trim();
    if (!name) {
      setCategoryError('Category name is required');
      return;
    }
    setCreatingCategory(true);
    try {
      await onCreateCategory(name, newCategoryColor);
      setNewCategoryName('');
      setNewCategoryColor(DEFAULT_COLOR);
    } catch (err) {
      setCategoryError(err instanceof Error ? err.message : 'Failed to create category');
    } finally {
      setCreatingCategory(false);
    }
  };

  const budgetedCategoryIds = new Set(budgets.map((b) => b.category_id));
  const availableCategories = categories.filter((c) => !budgetedCategoryIds.has(c.id));

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    if (!categoryId) {
      setError('Select a category');
      return;
    }
    const limitNum = Number(limit);
    if (!Number.isFinite(limitNum) || limitNum <= 0) {
      setError('Monthly limit must be greater than 0');
      return;
    }
    setSubmitting(true);
    try {
      await onSetBudget(categoryId, limitNum);
      setCategoryId('');
      setLimit('');
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Something went wrong');
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div className="flex flex-col gap-5">
      <div className="grid grid-cols-1 items-start gap-5 md:grid-cols-2">
        <Card>
          <CardHeader title="Categories" description="Organise expenses and colour-code your charts." />
          <CardContent className="flex flex-col gap-3">
            {categoryError && <Alert>{categoryError}</Alert>}
            <form onSubmit={handleCreateCategory} className="flex gap-2">
              <label
                className="flex size-8 shrink-0 cursor-pointer items-center justify-center rounded-md border border-input transition-colors hover:border-[var(--highlight)]"
                title="Pick a color"
              >
                <input
                  type="color"
                  className="color-swatch size-4"
                  value={newCategoryColor}
                  onChange={(e) => setNewCategoryColor(e.target.value)}
                  disabled={creatingCategory}
                  aria-label="New category color"
                />
              </label>
              <Input
                value={newCategoryName}
                onChange={(e) => setNewCategoryName(e.target.value)}
                placeholder="New category, e.g. Food"
                disabled={creatingCategory}
                aria-label="New category name"
              />
              <Button type="submit" variant="outline" disabled={creatingCategory}>
                <Plus />
                {creatingCategory ? 'Adding…' : 'Add'}
              </Button>
            </form>
            {categories.length > 0 && (
              <div className="-mx-1 flex max-h-72 flex-col overflow-y-auto">
                {categories.map((c) => (
                  <div
                    key={c.id}
                    className="group flex items-center justify-between gap-2 rounded-md px-1 py-1 transition-colors hover:bg-accent/60"
                  >
                    <div className="flex min-w-0 items-center gap-2.5">
                      <input
                        type="color"
                        className="color-swatch size-4 shrink-0"
                        value={c.color}
                        onChange={(e) => onUpdateCategoryColor(c.id, e.target.value)}
                        title="Change color"
                        aria-label={`Change ${c.name} color`}
                      />
                      <span className="truncate text-[13px]">{c.name}</span>
                    </div>
                    <Button
                      variant="ghost-destructive"
                      size="icon"
                      className="size-7 transition-opacity sm:opacity-0 sm:group-focus-within:opacity-100 sm:group-hover:opacity-100"
                      onClick={() => onDeleteCategory(c.id)}
                      aria-label={`Remove ${c.name}`}
                      title="Remove"
                    >
                      <Trash2 />
                    </Button>
                  </div>
                ))}
              </div>
            )}
          </CardContent>
        </Card>

        <Card as="form" onSubmit={handleSubmit}>
          <CardHeader title="Set monthly budget" description="Get warned as a category approaches its limit." />
          <CardContent className="flex flex-col gap-4">
            {error && <Alert>{error}</Alert>}
            <Field label="Category">
              <Select value={categoryId} onChange={(e) => setCategoryId(e.target.value ? Number(e.target.value) : '')}>
                <option value="">Select category</option>
                {availableCategories.map((c) => (
                  <option key={c.id} value={c.id}>
                    {c.name}
                  </option>
                ))}
              </Select>
            </Field>
            <Field label="Monthly limit">
              <Input
                type="number"
                inputMode="decimal"
                step="0.01"
                min="0"
                value={limit}
                onChange={(e) => setLimit(e.target.value)}
                placeholder="₹0.00"
                className="font-mono"
              />
            </Field>
          </CardContent>
          <CardFooter className="justify-end">
            <Button type="submit" disabled={submitting}>
              Set budget
            </Button>
          </CardFooter>
        </Card>
      </div>

      <section className="flex flex-col gap-3">
        <SectionTitle count={budgets.length}>Budget progress · this month</SectionTitle>
        {budgets.length === 0 ? (
          <EmptyState>No budgets set up yet.</EmptyState>
        ) : (
          <Card className="divide-y divide-border">
            {budgets.map((budget) => {
              const percentage = budget.monthly_limit > 0 ? (budget.spent / budget.monthly_limit) * 100 : 0;
              const status = budget.alert === 'over' ? 'over' : budget.alert === 'forecast_over' || budget.alert === 'warning' ? 'warning' : 'ok';
              return (
                <div key={budget.id} className="group flex flex-col gap-2.5 px-4 py-3.5">
                  <div className="flex items-center justify-between gap-3">
                    <div className="flex min-w-0 items-center gap-2">
                      <ColorDot color={budget.category_color} />
                      <span className="truncate text-[13px] font-medium">{budget.category_name}</span>
                    </div>
                    <div className="flex shrink-0 items-center gap-2">
                      <span className="font-mono text-[13px] tabular-nums">
                        {formatCurrency(budget.spent)}
                        <span className="text-subtle-foreground"> / {formatCurrency(budget.monthly_limit)}</span>
                      </span>
                      <Button
                        variant="ghost-destructive"
                        size="icon"
                        className="size-7 transition-opacity sm:opacity-0 sm:group-focus-within:opacity-100 sm:group-hover:opacity-100"
                        onClick={() => onDeleteBudget(budget.id)}
                        aria-label="Remove budget"
                        title="Remove budget"
                      >
                        <Trash2 />
                      </Button>
                    </div>
                  </div>
                  <div className="h-1.5 overflow-hidden rounded-full bg-muted">
                    <div
                      className={cn('h-full rounded-full transition-[width] duration-300', STATUS_STYLES[status].bar)}
                      style={{ width: `${Math.min(percentage, 100)}%` }}
                    />
                  </div>
                  <div className={cn('font-mono text-xs tabular-nums', STATUS_STYLES[status].text)}>
                    {Math.round(percentage)}% used · Upcoming {formatCurrency(budget.upcoming)} · Projected {formatCurrency(budget.projected)}
                    {budget.alert === 'forecast_over' && ' — Upcoming recurring expenses exceed this budget'}
                  </div>
                </div>
              );
            })}
          </Card>
        )}
      </section>
    </div>
  );
}
