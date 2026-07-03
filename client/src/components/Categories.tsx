import { useRef, useState } from 'react';
import type { Category } from '../types';

interface Props {
  categories: Category[];
  onCreate: (name: string, color: string) => Promise<void>;
  onUpdateColor: (id: number, color: string) => Promise<void>;
  onDelete: (id: number) => Promise<void>;
}

const DEFAULT_COLOR = '#6b7280';

export function Categories({ categories, onCreate, onUpdateColor, onDelete }: Props) {
  const [name, setName] = useState('');
  const [color, setColor] = useState(DEFAULT_COLOR);
  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const colorDebounceRef = useRef<Map<number, ReturnType<typeof setTimeout>>>(new Map());

  // Some browsers fire the color input's change event repeatedly while the
  // picker is open, not just once on commit. Debounce so dragging around the
  // picker sends a single request for the final color instead of a burst of
  // requests that can resolve out of order.
  const handleColorChange = (id: number, value: string) => {
    const pending = colorDebounceRef.current.get(id);
    if (pending) clearTimeout(pending);
    colorDebounceRef.current.set(
      id,
      setTimeout(() => {
        colorDebounceRef.current.delete(id);
        onUpdateColor(id, value);
      }, 300)
    );
  };

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    if (!name.trim()) {
      setError('Category name is required');
      return;
    }
    setSubmitting(true);
    try {
      await onCreate(name.trim(), color);
      setName('');
      setColor(DEFAULT_COLOR);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to create category');
    } finally {
      setSubmitting(false);
    }
  };

  const handleDelete = async (id: number) => {
    if (!confirm('Delete this category? Expenses using it will keep their history but lose the category link.')) return;
    await onDelete(id);
  };

  return (
    <div className="categories-page">
      <form className="expense-form" onSubmit={handleSubmit}>
        <h2>Add Category</h2>
        {error && <div className="error">{error}</div>}
        <div className="form-row">
          <label>
            Name
            <input
              type="text"
              value={name}
              onChange={(e) => setName(e.target.value)}
              placeholder="e.g. Baby"
              disabled={submitting}
            />
          </label>
          <label className="color-field">
            Color
            <input
              type="color"
              value={color}
              onChange={(e) => setColor(e.target.value)}
              disabled={submitting}
            />
          </label>
        </div>
        <div className="form-actions">
          <button type="submit" disabled={submitting}>
            {submitting ? 'Adding...' : 'Add Category'}
          </button>
        </div>
      </form>

      <div className="category-list">
        <h2>Categories</h2>
        {categories.length === 0 && <p className="empty-state">No categories yet.</p>}
        {categories.map((category) => (
          <div key={category.id} className="category-row">
            <div className="category-info">
              <input
                type="color"
                className="category-color-input"
                value={category.color}
                title="Change color"
                onChange={(e) => handleColorChange(category.id, e.target.value)}
              />
              <span className="category-name">{category.name}</span>
            </div>
            <button type="button" className="link danger" onClick={() => handleDelete(category.id)}>
              Remove
            </button>
          </div>
        ))}
      </div>
    </div>
  );
}
