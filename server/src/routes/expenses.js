import crypto from 'node:crypto';
import { Router, HttpError } from '../http.js';
import { pool, transaction } from '../db.js';
import { positiveId, categoryInFamily, amount, text, dateString, monthBounds, optionalText } from '../validation.js';

export const expensesRouter = Router();
const withCategory = `SELECT e.*, c.name AS category_name, c.color AS category_color FROM expenses e
  LEFT JOIN categories c ON c.id=e.category_id AND c.family_id=e.family_id`;
function filters(req) {
  const params = [req.familyId], clauses = ['e.family_id=$1'];
  const add = (value, sql) => { params.push(value); clauses.push(sql.replace('?', `$${params.length}`)); };
  if (req.query.category_id) add(positiveId(req.query.category_id), 'e.category_id=?');
  if (req.query.month) {
    const [start, end] = monthBounds(req.query.month);
    add(start, 'e.date >= ?::date'); add(end, 'e.date < ?::date');
  }
  if (req.query.from) add(dateString(req.query.from), 'e.date >= ?::date');
  if (req.query.to) add(dateString(req.query.to), 'e.date < ?::date');
  if (req.query.q) {
    if (typeof req.query.q !== 'string' || req.query.q.length > 200) throw new HttpError(400, 'Search is too long');
    params.push(`%${req.query.q.replace(/[\\%_]/g, '\\$&')}%`);
    clauses.push(`(e.description ILIKE $${params.length} OR e.notes ILIKE $${params.length})`);
  }
  return { params, where: clauses.join(' AND ') };
}
expensesRouter.get('/summary', async (req, res) => {
  const { params, where } = filters(req);
  const { rows } = await pool.query(`SELECT to_char(e.date, 'YYYY-MM') || '-01' AS date,
    e.category_id, c.name AS category_name, c.color AS category_color, SUM(e.amount) AS amount
    FROM expenses e LEFT JOIN categories c ON c.id=e.category_id AND c.family_id=e.family_id
    WHERE ${where} GROUP BY to_char(e.date, 'YYYY-MM'), e.category_id, c.name, c.color ORDER BY date`, params);
  // Chart projections only, never editable expense records.
  res.json(rows);
});
expensesRouter.get('/', async (req, res) => {
  const { params, where } = filters(req);
  const limit = req.query.limit ? positiveId(req.query.limit, 'limit') : 100;
  if (limit > 200) throw new HttpError(400, 'limit must not exceed 200');
  const { rows: totals } = await pool.query(`SELECT count(*)::integer AS total, COALESCE(SUM(e.amount),0) AS total_amount FROM expenses e WHERE ${where}`, params);
  const { rows: years } = await pool.query('SELECT DISTINCT EXTRACT(YEAR FROM date)::integer AS year FROM expenses WHERE family_id=$1 ORDER BY year DESC', [req.familyId]);
  let cursorClause = '';
  if (req.query.cursor) {
    let cursor;
    try { cursor = JSON.parse(Buffer.from(req.query.cursor, 'base64url').toString()); } catch { throw new HttpError(400, 'Invalid cursor'); }
    params.push(dateString(cursor?.date), positiveId(cursor?.id));
    cursorClause = ` AND (e.date,e.id) < ($${params.length - 1}::date,$${params.length}::integer)`;
  }
  params.push(limit + 1);
  const { rows } = await pool.query(`${withCategory} WHERE ${where}${cursorClause} ORDER BY e.date DESC,e.id DESC LIMIT $${params.length}`, params);
  const items = rows.slice(0, limit), last = items.at(-1);
  res.json({ items, nextCursor: rows.length > limit ? Buffer.from(JSON.stringify({ date: last.date, id: last.id })).toString('base64url') : null,
    ...totals[0], years: years.map(r => r.year) });
});
expensesRouter.post('/', async (req, res) => {
  const input = req.body;
  const categoryId = input.category_id == null || input.category_id === '' ? null : positiveId(input.category_id,'category_id');
  const values = [req.familyId, text(input.description,'description'), amount(input.amount), categoryId, dateString(input.date), optionalText(input.notes)];
  const key = req.get('Idempotency-Key');
  if (key && !/^[a-zA-Z0-9_-]{8,128}$/.test(key)) throw new HttpError(400, 'Invalid Idempotency-Key');
  const hash = crypto.createHash('sha256').update(JSON.stringify(values)).digest('hex');
  const result = await transaction(async db => {
    if (key) {
      await db.query('SELECT pg_advisory_xact_lock(hashtextextended($1,0))', [`${req.familyId}:${key}`]);
      const { rows } = await db.query('SELECT * FROM expense_requests WHERE family_id=$1 AND key=$2', [req.familyId,key]);
      if (rows[0]) {
        if (rows[0].request_hash !== hash) throw new HttpError(409, 'Idempotency key was used for different input');
        return { expense: rows[0].response, replay: true };
      }
    }
    await categoryInFamily(db,req.familyId,categoryId);
    const { rows } = await db.query(`INSERT INTO expenses (family_id,description,amount,category_id,date,notes)
      VALUES ($1,$2,$3,$4,$5,$6) RETURNING id`, values);
    const { rows: full } = await db.query(`${withCategory} WHERE e.id=$1 AND e.family_id=$2`, [rows[0].id,req.familyId]);
    if (key) await db.query('INSERT INTO expense_requests (family_id,key,request_hash,response) VALUES ($1,$2,$3,$4)', [req.familyId,key,hash,full[0]]);
    return { expense: full[0], replay: false };
  });
  res.status(result.replay ? 200 : 201).json(result.expense);
});
expensesRouter.get('/:id', async (req, res) => {
  const id = positiveId(req.params.id);
  const { rows } = await pool.query(`${withCategory} WHERE e.id=$1 AND e.family_id=$2`, [id, req.familyId]);
  if (!rows[0]) throw new HttpError(404, 'Expense not found');
  res.json(rows[0]);
});
expensesRouter.put('/:id', async (req, res) => {
  const id = positiveId(req.params.id), input = req.body;
  const { rows: existing } = await pool.query('SELECT * FROM expenses WHERE id=$1 AND family_id=$2', [id, req.familyId]);
  if (!existing[0]) throw new HttpError(404, 'Expense not found');
  const version = positiveId(input.version, 'version');
  const current = { ...existing[0], ...input };
  const categoryId = await categoryInFamily(pool, req.familyId, current.category_id);
  const { rowCount } = await pool.query(`UPDATE expenses SET description=$1,amount=$2,category_id=$3,date=$4,notes=$5,version=version+1
    WHERE id=$6 AND family_id=$7 AND version=$8`, [text(current.description,'description'), amount(current.amount), categoryId,
      dateString(current.date), optionalText(current.notes), id, req.familyId, version]);
  if (!rowCount) throw new HttpError(409, 'Expense changed; reload before editing');
  const { rows } = await pool.query(`${withCategory} WHERE e.id=$1 AND e.family_id=$2`, [id, req.familyId]);
  res.json(rows[0]);
});
expensesRouter.delete('/:id', async (req, res) => {
  await pool.query('DELETE FROM expenses WHERE id=$1 AND family_id=$2', [positiveId(req.params.id), req.familyId]);
  res.status(204).end();
});
