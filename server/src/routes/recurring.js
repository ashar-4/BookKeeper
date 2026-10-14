import { Router, HttpError } from '../http.js';
import { pool } from '../db.js';
import { categoryInFamily, text, dateString, positiveId, optionalText, amount as validateAmount } from '../validation.js';
import { nextDueDate } from '../recurringProcessor.js';

export const recurringRouter = Router();

const withCategory = `
  SELECT recurring_expenses.*, categories.name AS category_name, categories.color AS category_color
  FROM recurring_expenses
  LEFT JOIN categories ON categories.id = recurring_expenses.category_id AND categories.family_id = recurring_expenses.family_id
`;

const FREQUENCIES = ['weekly', 'monthly', 'yearly'];

recurringRouter.get('/', async (req, res) => {
  const { rows } = await pool.query(
    `${withCategory} WHERE recurring_expenses.family_id = $1 ORDER BY recurring_expenses.active DESC, recurring_expenses.description`,
    [req.familyId]
  );
  res.json(rows.map(rule => ({ ...rule, next_due_date: nextDueDate(rule) })));
});

recurringRouter.post('/', async (req, res) => {
  const { description, amount, category_id, frequency, start_date, notes } = req.body;
  if (!description || typeof description !== 'string') {
    return res.status(400).json({ error: 'description is required' });
  }
  const amountNum = validateAmount(amount);
  const categoryId = await categoryInFamily(pool, req.familyId, category_id);
  text(description, 'description');
  dateString(start_date, 'start_date');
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
    [req.familyId, description.trim(), amountNum, categoryId, frequency, start_date, optionalText(notes)]
  );

  const { rows: full } = await pool.query(`${withCategory} WHERE recurring_expenses.id = $1 AND recurring_expenses.family_id = $2`, [rows[0].id, req.familyId]);
  res.status(201).json({ ...full[0], next_due_date: nextDueDate(full[0]) });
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
  if (description !== undefined) text(description, 'description');
  if (start_date !== undefined) dateString(start_date, 'start_date');
  if (active !== undefined && typeof active !== 'boolean') throw new HttpError(400, 'active must be boolean');
  const categoryId = await categoryInFamily(pool, req.familyId, category_id !== undefined ? category_id : existing.category_id);
  const version = positiveId(req.body.version, 'version');
  if (existing.last_generated_date && ((start_date && start_date !== existing.start_date) || (frequency && frequency !== existing.frequency))) throw new HttpError(409, 'Create a new rule to change a schedule that has generated expenses');
  const amountNum = amount !== undefined ? validateAmount(amount) : existing.amount;
  if (!Number.isFinite(amountNum) || amountNum <= 0) {
    return res.status(400).json({ error: 'amount must be a positive number' });
  }
  if (frequency !== undefined && !FREQUENCIES.includes(frequency)) {
    return res.status(400).json({ error: 'frequency must be weekly, monthly, or yearly' });
  }

  const { rowCount } = await pool.query(
    `UPDATE recurring_expenses
     SET description = $1, amount = $2, category_id = $3, frequency = $4, start_date = $5, notes = $6, active = $7, version = version + 1
     WHERE id = $8 AND family_id = $9 AND version = $10`,
    [
      description !== undefined ? description.trim() : existing.description,
      amountNum,
      categoryId,
      frequency !== undefined ? frequency : existing.frequency,
      start_date !== undefined ? start_date : existing.start_date,
      notes !== undefined ? optionalText(notes) : existing.notes,
      active !== undefined ? active : existing.active,
      req.params.id,
      req.familyId,
      version,
    ]
  );

  if (!rowCount) throw new HttpError(409, 'Recurring rule changed; reload before editing');
  const { rows } = await pool.query(`${withCategory} WHERE recurring_expenses.id = $1 AND recurring_expenses.family_id = $2`, [req.params.id, req.familyId]);
  res.json({ ...rows[0], next_due_date: nextDueDate(rows[0]) });
});

recurringRouter.delete('/:id', async (req, res) => {
  await pool.query('DELETE FROM recurring_expenses WHERE id = $1 AND family_id = $2', [
    req.params.id,
    req.familyId,
  ]);
  res.status(204).end();
});
