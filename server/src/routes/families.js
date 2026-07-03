import { Router } from 'express';
import { pool } from '../db.js';

export const familiesRouter = Router();

familiesRouter.get('/', async (req, res) => {
  const { rows } = await pool.query(
    'SELECT id, name, user_id, created_at FROM families WHERE user_id = $1 ORDER BY created_at DESC',
    [req.userId]
  );
  res.json(rows);
});

familiesRouter.get('/:id', async (req, res) => {
  const { rows } = await pool.query(
    'SELECT id, name, user_id, created_at FROM families WHERE id = $1 AND user_id = $2',
    [req.params.id, req.userId]
  );
  if (rows.length === 0) {
    return res.status(404).json({ error: 'Family not found' });
  }
  res.json(rows[0]);
});

familiesRouter.post('/', async (req, res) => {
  const { name } = req.body;
  if (!name || typeof name !== 'string') {
    return res.status(400).json({ error: 'name is required' });
  }

  try {
    const { rows } = await pool.query(
      'INSERT INTO families (user_id, name) VALUES ($1, $2) RETURNING id, name, user_id, created_at',
      [req.userId, name.trim()]
    );
    res.status(201).json(rows[0]);
  } catch (err) {
    res.status(500).json({ error: 'Failed to create family' });
  }
});
