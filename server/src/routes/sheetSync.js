import { Router } from 'express';
import { pool } from '../db.js';
import { syncFamilySheet, extractSheetId } from '../googleSheets.js';

export const sheetSyncRouter = Router();

const requireOwner = (req, res, next) => {
  if (req.familyRole !== 'owner') {
    return res.status(403).json({ error: 'Only the family owner can configure Google Sheet sync' });
  }
  next();
};

sheetSyncRouter.get('/', async (req, res) => {
  const { rows } = await pool.query(
    'SELECT sheet_id, sheet_range, last_synced_row, updated_at FROM google_sheet_configs WHERE family_id = $1',
    [req.familyId]
  );
  res.json(rows[0] || null);
});

sheetSyncRouter.put('/', requireOwner, async (req, res) => {
  const { sheet_url, sheet_range } = req.body;
  if (!sheet_url || typeof sheet_url !== 'string') {
    return res.status(400).json({ error: 'sheet_url is required' });
  }
  const sheetId = extractSheetId(sheet_url);
  const range = (typeof sheet_range === 'string' && sheet_range.trim()) || 'Form Responses 1';

  // last_synced_row is intentionally omitted from the UPDATE branch so editing
  // the range on an already-connected sheet doesn't re-import old rows.
  await pool.query(
    `INSERT INTO google_sheet_configs (family_id, sheet_id, sheet_range, last_synced_row)
     VALUES ($1, $2, $3, 1)
     ON CONFLICT (family_id) DO UPDATE SET sheet_id = $2, sheet_range = $3, updated_at = now()`,
    [req.familyId, sheetId, range]
  );

  const { rows } = await pool.query(
    'SELECT sheet_id, sheet_range, last_synced_row, updated_at FROM google_sheet_configs WHERE family_id = $1',
    [req.familyId]
  );
  res.json(rows[0]);
});

sheetSyncRouter.delete('/', requireOwner, async (req, res) => {
  await pool.query('DELETE FROM google_sheet_configs WHERE family_id = $1', [req.familyId]);
  res.status(204).end();
});

sheetSyncRouter.post('/sync', async (req, res) => {
  try {
    const result = await syncFamilySheet(req.familyId);
    res.json(result);
  } catch (err) {
    res.status(502).json({ error: err.message });
  }
});
