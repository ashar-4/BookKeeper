import { Router } from 'express';
import { pool } from '../db.js';

export const budgetsRouter = Router();

budgetsRouter.get('/', async (req, res) => {
  const now = new Date();
  const currentMonth = `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}`;

  const { rows } = await pool.query(
    `SELECT budgets.*, categories.name AS category_name, categories.color AS category_color,
       COALESCE((
         SELECT SUM(amount) FROM expenses
         WHERE expenses.category_id = budgets.category_id
           AND expenses.family_id = budgets.family_id
           AND to_char(expenses.date, 'YYYY-MM') = $1
       ), 0) AS spent
     FROM budgets
     JOIN categories ON categories.id = budgets.category_id
     WHERE budgets.family_id = $2
     ORDER BY categories.name`,
    [currentMonth, req.familyId]
  );
  res.json(rows);
});

budgetsRouter.post('/', async (req, res) => {
  const { category_id, monthly_limit } = req.body;
  if (!category_id) {
    return res.status(400).json({ error: 'category_id is required' });
  }
  const limitNum = Number(monthly_limit);
  if (!Number.isFinite(limitNum) || limitNum <= 0) {
    return res.status(400).json({ error: 'monthly_limit must be a positive number' });
  }

  const { rows } = await pool.query(
    `INSERT INTO budgets (family_id, category_id, monthly_limit) VALUES ($1, $2, $3)
     ON CONFLICT (family_id, category_id) DO UPDATE SET monthly_limit = $3
     RETURNING id`,
    [req.familyId, category_id, limitNum]
  );

  const now = new Date();
  const currentMonth = `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}`;
  const { rows: full } = await pool.query(
    `SELECT budgets.*, categories.name AS category_name, categories.color AS category_color,
       COALESCE((
         SELECT SUM(amount) FROM expenses
         WHERE expenses.category_id = budgets.category_id
           AND expenses.family_id = budgets.family_id
           AND to_char(expenses.date, 'YYYY-MM') = $2
       ), 0) AS spent
     FROM budgets JOIN categories ON categories.id = budgets.category_id WHERE budgets.id = $1`,
    [rows[0].id, currentMonth]
  );
  res.status(201).json(full[0]);
});

budgetsRouter.delete('/:id', async (req, res) => {
  await pool.query('DELETE FROM budgets WHERE id = $1 AND family_id = $2', [
    req.params.id,
    req.familyId,
  ]);
  res.status(204).end();
});
