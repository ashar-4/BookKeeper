import { Router } from 'express';
import { pool } from '../db.js';
import { processDueRecurringExpenses } from '../recurringProcessor.js';
import { syncFamilySheet } from '../googleSheets.js';

export const expensesRouter = Router();

const withCategory = `
  SELECT expenses.*, categories.name AS category_name, categories.color AS category_color
  FROM expenses
  LEFT JOIN categories ON categories.id = expenses.category_id
`;

expensesRouter.get('/', async (req, res) => {
  await processDueRecurringExpenses();
  try {
    await syncFamilySheet(req.familyId);
  } catch (err) {
    // Don't let a Google API hiccup break loading the expense list.
    console.error('Google Sheet sync failed:', err.message);
  }

  const { category_id, month } = req.query;
  const clauses = ['expenses.family_id = $1'];
  const params = [req.familyId];

  if (category_id) {
    params.push(category_id);
    clauses.push(`expenses.category_id = $${params.length}`);
  }
  if (month) {
    params.push(month);
    clauses.push(`to_char(expenses.date, 'YYYY-MM') = $${params.length}`);
  }

  const where = `WHERE ${clauses.join(' AND ')}`;
  const { rows } = await pool.query(
    `${withCategory} ${where} ORDER BY expenses.date DESC, expenses.id DESC`,
    params
  );
  res.json(rows);
});

expensesRouter.post('/', async (req, res) => {
  const { description, amount, category_id, date, notes } = req.body;
  if (!description || typeof description !== 'string') {
    return res.status(400).json({ error: 'description is required' });
  }
  const amountNum = Number(amount);
  if (!Number.isFinite(amountNum) || amountNum <= 0) {
    return res.status(400).json({ error: 'amount must be a positive number' });
  }
  if (!date) {
    return res.status(400).json({ error: 'date is required' });
  }

  const { rows } = await pool.query(
    `INSERT INTO expenses (family_id, description, amount, category_id, date, notes)
     VALUES ($1, $2, $3, $4, $5, $6)
     RETURNING id`,
    [req.familyId, description.trim(), amountNum, category_id || null, date, notes || null]
  );

  const { rows: expenseRows } = await pool.query(`${withCategory} WHERE expenses.id = $1`, [
    rows[0].id,
  ]);
  res.status(201).json(expenseRows[0]);
});

expensesRouter.put('/:id', async (req, res) => {
  const { rows: existingRows } = await pool.query(
    'SELECT * FROM expenses WHERE id = $1 AND family_id = $2',
    [req.params.id, req.familyId]
  );
  const existing = existingRows[0];
  if (!existing) {
    return res.status(404).json({ error: 'Expense not found' });
  }

  const { description, amount, category_id, date, notes } = req.body;
  const amountNum = amount !== undefined ? Number(amount) : existing.amount;
  if (!Number.isFinite(amountNum) || amountNum <= 0) {
    return res.status(400).json({ error: 'amount must be a positive number' });
  }

  await pool.query(
    `UPDATE expenses SET description = $1, amount = $2, category_id = $3, date = $4, notes = $5
     WHERE id = $6`,
    [
      description !== undefined ? description.trim() : existing.description,
      amountNum,
      category_id !== undefined ? category_id : existing.category_id,
      date !== undefined ? date : existing.date,
      notes !== undefined ? notes : existing.notes,
      req.params.id,
    ]
  );

  const { rows } = await pool.query(`${withCategory} WHERE expenses.id = $1`, [req.params.id]);
  res.json(rows[0]);
});

expensesRouter.delete('/:id', async (req, res) => {
  await pool.query('DELETE FROM expenses WHERE id = $1 AND family_id = $2', [
    req.params.id,
    req.familyId,
  ]);
  res.status(204).end();
});
