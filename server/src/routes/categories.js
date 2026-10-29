import { Router } from '../http.js';
import { pool } from '../db.js';
import { text } from '../validation.js';

export const categoriesRouter = Router();

categoriesRouter.get('/', async (req, res) => {
  const { rows } = await pool.query(
    'SELECT * FROM categories WHERE family_id = $1 ORDER BY name',
    [req.familyId]
  );
  res.json(rows);
});

categoriesRouter.post('/', async (req, res) => {
  const { name, color } = req.body;
  if (!name || typeof name !== 'string') {
    return res.status(400).json({ error: 'name is required' });
  }
  const categoryName = text(name, 'name');
  try {
    const { rows } = await pool.query(
      'INSERT INTO categories (family_id, name, color) VALUES ($1, $2, $3) RETURNING *',
      [req.familyId, categoryName, color || '#6b7280']
    );
    res.status(201).json(rows[0]);
  } catch (err) {
    if (err.code === '23505') {
      return res.status(400).json({ error: 'Category name already exists in this family' });
    }
    res.status(500).json({ error: 'Failed to create category' });
  }
});

categoriesRouter.patch('/:id', async (req, res) => {
  const { color } = req.body;
  if (!color || typeof color !== 'string') {
    return res.status(400).json({ error: 'color is required' });
  }
  const { rows } = await pool.query(
    'UPDATE categories SET color = $1 WHERE id = $2 AND family_id = $3 RETURNING *',
    [color, req.params.id, req.familyId]
  );
  if (!rows[0]) {
    return res.status(404).json({ error: 'Category not found' });
  }
  res.json(rows[0]);
});

categoriesRouter.delete('/:id', async (req, res) => {
  await pool.query('DELETE FROM categories WHERE id = $1 AND family_id = $2', [
    req.params.id,
    req.familyId,
  ]);
  res.status(204).end();
});
