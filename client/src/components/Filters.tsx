import type { Category } from '../types';

export type PeriodType = 'all' | 'day' | 'month' | 'year';

interface Props {
  categories: Category[];
  categoryFilter: number | null;
  onCategoryFilterChange: (id: number | null) => void;
  periodType: PeriodType;
  periodValue: string;
  onPeriodChange: (type: PeriodType, value: string) => void;
  availableYears: number[];
}

const PERIOD_OPTIONS: { type: PeriodType; label: string }[] = [
  { type: 'all', label: 'All time' },
  { type: 'day', label: 'Day' },
  { type: 'month', label: 'Month' },
  { type: 'year', label: 'Year' },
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
}: Props) {
  const handlePeriodTypeChange = (type: PeriodType) => {
    if (type === periodType) return;
    if (type === 'all') return onPeriodChange('all', '');
    if (type === 'day') return onPeriodChange('day', today());
    if (type === 'month') return onPeriodChange('month', currentMonth());
    if (type === 'year') return onPeriodChange('year', currentYear());
  };

  const hasActiveFilters = categoryFilter !== null || periodType !== 'all';

  return (
    <section className="filters">
      <div className="period-toggle">
        {PERIOD_OPTIONS.map((opt) => (
          <button
            key={opt.type}
            type="button"
            className={periodType === opt.type ? 'period-btn active' : 'period-btn'}
            onClick={() => handlePeriodTypeChange(opt.type)}
          >
            {opt.label}
          </button>
        ))}
      </div>

      {periodType === 'day' && (
        <label>
          Date
          <input type="date" value={periodValue} onChange={(e) => onPeriodChange('day', e.target.value)} />
        </label>
      )}
      {periodType === 'month' && (
        <label>
          Month
          <input type="month" value={periodValue} onChange={(e) => onPeriodChange('month', e.target.value)} />
        </label>
      )}
      {periodType === 'year' && (
        <label>
          Year
          <select value={periodValue} onChange={(e) => onPeriodChange('year', e.target.value)}>
            {availableYears.map((y) => (
              <option key={y} value={y}>
                {y}
              </option>
            ))}
          </select>
        </label>
      )}

      <label>
        Category
        <select
          value={categoryFilter ?? ''}
          onChange={(e) => onCategoryFilterChange(e.target.value ? Number(e.target.value) : null)}
        >
          <option value="">All</option>
          {categories.map((c) => (
            <option key={c.id} value={c.id}>
              {c.name}
            </option>
          ))}
        </select>
      </label>

      {hasActiveFilters && (
        <button
          type="button"
          className="secondary"
          onClick={() => {
            onCategoryFilterChange(null);
            onPeriodChange('all', '');
          }}
        >
          Clear filters
        </button>
      )}
    </section>
  );
}
