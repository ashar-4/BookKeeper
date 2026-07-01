import { Router } from 'express';
import { pool } from '../db.js';

export const categoriesRouter = Router();

categoriesRouter.get('/', async (req, res) => {
  const { rows } = await pool.query('SELECT * FROM categories ORDER BY name');
  res.json(rows);
});

categoriesRouter.post('/', async (req, res) => {
  const { name, color } = req.body;
  if (!name || typeof name !== 'string') {
    return res.status(400).json({ error: 'name is required' });
  }
  try {
    const { rows } = await pool.query(
      'INSERT INTO categories (name, color) VALUES ($1, $2) RETURNING *',
      [name.trim(), color || '#6b7280']
    );
    res.status(201).json(rows[0]);
  } catch (err) {
    res.status(400).json({ error: 'Category name must be unique' });
  }
});

categoriesRouter.delete('/:id', async (req, res) => {
  await pool.query('DELETE FROM categories WHERE id = $1', [req.params.id]);
  res.status(204).end();
});
