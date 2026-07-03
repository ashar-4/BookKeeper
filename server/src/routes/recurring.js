import { Router } from 'express';
import { pool } from '../db.js';

export const recurringRouter = Router();

const withCategory = `
  SELECT recurring_expenses.*, categories.name AS category_name, categories.color AS category_color
  FROM recurring_expenses
  LEFT JOIN categories ON categories.id = recurring_expenses.category_id
`;

const FREQUENCIES = ['weekly', 'monthly', 'yearly'];

recurringRouter.get('/', async (req, res) => {
  const { rows } = await pool.query(
    `${withCategory} WHERE recurring_expenses.family_id = $1 ORDER BY recurring_expenses.active DESC, recurring_expenses.description`,
    [req.familyId]
  );
  res.json(rows);
});

recurringRouter.post('/', async (req, res) => {
  const { description, amount, category_id, frequency, start_date, notes } = req.body;
  if (!description || typeof description !== 'string') {
    return res.status(400).json({ error: 'description is required' });
  }
  const amountNum = Number(amount);
  if (!Number.isFinite(amountNum) || amountNum <= 0) {
    return res.status(400).json({ error: 'amount must be a positive number' });
  }
  if (!FREQUENCIES.includes(frequency)) {
    return res.status(400).json({ error: 'frequency must be weekly, monthly, or yearly' });
  }
  if (!start_date) {
    return res.status(400).json({ error: 'start_date is required' });
  }

  const { rows } = await pool.query(
    `INSERT INTO recurring_expenses (family_id, description, amount, category_id, frequency, start_date, notes)
     VALUES ($1, $2, $3, $4, $5, $6, $7)
     RETURNING id`,
    [req.familyId, description.trim(), amountNum, category_id || null, frequency, start_date, notes || null]
  );

  const { rows: full } = await pool.query(`${withCategory} WHERE recurring_expenses.id = $1 AND recurring_expenses.family_id = $2`, [rows[0].id, req.familyId]);
  res.status(201).json(full[0]);
});

recurringRouter.put('/:id', async (req, res) => {
  const { rows: existingRows } = await pool.query(
    'SELECT * FROM recurring_expenses WHERE id = $1 AND family_id = $2',
    [req.params.id, req.familyId]
  );
  const existing = existingRows[0];
  if (!existing) {
    return res.status(404).json({ error: 'Recurring expense not found' });
  }

  const { description, amount, category_id, frequency, start_date, notes, active } = req.body;
  const amountNum = amount !== undefined ? Number(amount) : existing.amount;
  if (!Number.isFinite(amountNum) || amountNum <= 0) {
    return res.status(400).json({ error: 'amount must be a positive number' });
  }
  if (frequency !== undefined && !FREQUENCIES.includes(frequency)) {
    return res.status(400).json({ error: 'frequency must be weekly, monthly, or yearly' });
  }

  await pool.query(
    `UPDATE recurring_expenses
     SET description = $1, amount = $2, category_id = $3, frequency = $4, start_date = $5, notes = $6, active = $7
     WHERE id = $8 AND family_id = $9`,
    [
      description !== undefined ? description.trim() : existing.description,
      amountNum,
      category_id !== undefined ? category_id : existing.category_id,
      frequency !== undefined ? frequency : existing.frequency,
      start_date !== undefined ? start_date : existing.start_date,
      notes !== undefined ? notes : existing.notes,
      active !== undefined ? active : existing.active,
      req.params.id,
      req.familyId,
    ]
  );

  const { rows } = await pool.query(`${withCategory} WHERE recurring_expenses.id = $1 AND recurring_expenses.family_id = $2`, [req.params.id, req.familyId]);
  res.json(rows[0]);
});

recurringRouter.delete('/:id', async (req, res) => {
  await pool.query('DELETE FROM recurring_expenses WHERE id = $1 AND family_id = $2', [
    req.params.id,
    req.familyId,
  ]);
  res.status(204).end();
});
