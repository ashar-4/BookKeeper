import { Search, X } from 'lucide-react';
import type { Category } from '../types';
import { cn } from '../lib/utils';
import { Card } from './ui/card';
import { Field } from './ui/field';
import { Input, Select } from './ui/input';
import { Button } from './ui/button';

export type PeriodType = 'all' | 'day' | 'month' | 'year';

interface Props {
  categories: Category[];
  categoryFilter: number | null;
  onCategoryFilterChange: (id: number | null) => void;
  periodType: PeriodType;
  periodValue: string;
  onPeriodChange: (type: PeriodType, value: string) => void;
  availableYears: number[];
  searchQuery: string;
  onSearchChange: (query: string) => void;
}

const PERIOD_OPTIONS: { type: PeriodType; label: string }[] = [
  { type: 'all', label: 'All time' },
  { type: 'day', label: 'Day' },
  { type: 'month', label: 'Month' },
  { type: 'year', label: 'Year' },
];

const MONTH_NAMES = [
  'January',
  'February',
  'March',
  'April',
  'May',
  'June',
  'July',
  'August',
  'September',
  'October',
  'November',
  'December',
];

const today = () => new Date().toISOString().slice(0, 10);
const currentMonth = () => new Date().toISOString().slice(0, 7);
const currentYear = () => String(new Date().getFullYear());

export function Filters({
  categories,
  categoryFilter,
  onCategoryFilterChange,
  periodType,
  periodValue,
  onPeriodChange,
  availableYears,
  searchQuery,
  onSearchChange,
}: Props) {
  const handlePeriodTypeChange = (type: PeriodType) => {
    if (type === periodType) return;
    if (type === 'all') return onPeriodChange('all', '');
    if (type === 'day') return onPeriodChange('day', today());
    if (type === 'month') return onPeriodChange('month', currentMonth());
    if (type === 'year') return onPeriodChange('year', currentYear());
  };

  const hasActiveFilters = categoryFilter !== null || periodType !== 'all' || searchQuery.trim() !== '';

  const [monthYearPart, monthMonthPart] = periodValue.split('-');

  return (
    <Card as="section" className="flex flex-col gap-3 p-3 sm:flex-row sm:flex-wrap sm:items-end">
      <div className="flex flex-col gap-1.5">
        <span className="text-xs font-medium text-muted-foreground">Period</span>
        <div className="flex h-8 rounded-md border border-input bg-muted/60 p-0.5 dark:bg-white/[0.02]">
          {PERIOD_OPTIONS.map((opt) => {
            const active = periodType === opt.type;
            return (
              <button
                key={opt.type}
                type="button"
                onClick={() => handlePeriodTypeChange(opt.type)}
                className={cn(
                  'flex-1 cursor-pointer rounded-[5px] px-2.5 text-xs font-medium whitespace-nowrap transition-all',
                  active
                    ? 'bg-background text-foreground shadow-[0_0_0_1px_var(--input),0_1px_2px_rgba(0,0,0,0.1)] dark:bg-accent'
                    : 'text-muted-foreground hover:text-foreground'
                )}
              >
                {opt.label}
              </button>
            );
          })}
        </div>
      </div>

      {periodType === 'day' && (
        <Field label="Date" className="sm:max-w-40">
          <Input type="date" value={periodValue} onChange={(e) => onPeriodChange('day', e.target.value)} />
        </Field>
      )}
      {periodType === 'month' && (
        <>
          <Field label="Month" className="sm:max-w-36">
            <Select
              value={monthMonthPart}
              onChange={(e) => onPeriodChange('month', `${monthYearPart}-${e.target.value}`)}
            >
              {MONTH_NAMES.map((name, i) => {
                const value = String(i + 1).padStart(2, '0');
                return (
                  <option key={value} value={value}>
                    {name}
                  </option>
                );
              })}
            </Select>
          </Field>
          <Field label="Year" className="sm:max-w-28">
            <Select
              value={monthYearPart}
              onChange={(e) => onPeriodChange('month', `${e.target.value}-${monthMonthPart}`)}
            >
              {availableYears.map((y) => (
                <option key={y} value={y}>
                  {y}
                </option>
              ))}
            </Select>
          </Field>
        </>
      )}
      {periodType === 'year' && (
        <Field label="Year" className="sm:max-w-28">
          <Select value={periodValue} onChange={(e) => onPeriodChange('year', e.target.value)}>
            {availableYears.map((y) => (
              <option key={y} value={y}>
                {y}
              </option>
            ))}
          </Select>
        </Field>
      )}

      <Field label="Search" className="sm:min-w-48">
        <div className="relative">
          <Search className="pointer-events-none absolute top-1/2 left-2.5 size-3.5 -translate-y-1/2 text-subtle-foreground" />
          <Input
            placeholder="Description or notes"
            value={searchQuery}
            onChange={(e) => onSearchChange(e.target.value)}
            className="pl-8"
          />
        </div>
      </Field>

      <Field label="Category" className="sm:max-w-44">
        <Select
          value={categoryFilter ?? ''}
          onChange={(e) => onCategoryFilterChange(e.target.value ? Number(e.target.value) : null)}
        >
          <option value="">All categories</option>
          {categories.map((c) => (
            <option key={c.id} value={c.id}>
              {c.name}
            </option>
          ))}
        </Select>
      </Field>

      {hasActiveFilters && (
        <Button
          variant="ghost"
          onClick={() => {
            onCategoryFilterChange(null);
            onPeriodChange('all', '');
            onSearchChange('');
          }}
        >
          <X />
          Clear
        </Button>
      )}
    </Card>
  );
}
