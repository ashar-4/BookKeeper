import { Router, HttpError } from '../http.js';
import { pool, transaction } from '../db.js';
import { syncFamilySheet, extractSheetId, retryImportRow } from '../googleSheets.js';
import { requireFamilyOwner } from './families.js';
import { positiveId, text } from '../validation.js';

export const sheetSyncRouter = Router();
const selectConfig = 'SELECT sheet_id, sheet_range, last_synced_row, updated_at, last_error FROM google_sheet_configs WHERE family_id=$1';
sheetSyncRouter.get('/', async (req, res) => {
  const { rows } = await pool.query(selectConfig, [req.familyId]);
  res.json(rows[0] || null);
});
sheetSyncRouter.put('/', requireFamilyOwner, async (req, res) => {
  const sheetId = extractSheetId(text(req.body.sheet_url, 'sheet_url'));
  if (!/^[a-zA-Z0-9_-]+$/.test(sheetId)) throw new HttpError(400, 'Invalid spreadsheet ID');
  const range = req.body.sheet_range ? text(req.body.sheet_range, 'sheet_range') : 'Form Responses 1';
  await transaction(async db => {
    await db.query('SELECT id FROM families WHERE id=$1 FOR UPDATE', [req.familyId]);
    const { rows: actor } = await db.query('SELECT role FROM family_members WHERE family_id=$1 AND user_id=$2', [req.familyId, req.userId]);
    if (actor[0]?.role !== 'owner') throw new HttpError(403, 'Only an owner can configure sync');
    const { rowCount } = await db.query('SELECT sheet_id FROM sheet_bindings WHERE sheet_id=$1 AND family_id=$2', [sheetId, req.familyId]);
    if (!rowCount) throw new HttpError(403, 'This spreadsheet has not been authorized for this family by the administrator');
    await db.query(`INSERT INTO google_sheet_configs (family_id, sheet_id, sheet_range) VALUES ($1,$2,$3)
      ON CONFLICT (family_id) DO UPDATE SET sheet_id=$2, sheet_range=$3,
      last_synced_row=CASE WHEN google_sheet_configs.sheet_id=$2 AND google_sheet_configs.sheet_range=$3 THEN google_sheet_configs.last_synced_row ELSE 1 END,
      revision=google_sheet_configs.revision+1, connection_token=md5(random()::text || clock_timestamp()::text), last_error=NULL, updated_at=now()`, [req.familyId, sheetId, range]);
  });
  const { rows } = await pool.query(selectConfig, [req.familyId]);
  res.json(rows[0]);
});
sheetSyncRouter.delete('/', requireFamilyOwner, async (req, res) => {
  await transaction(async db => {
    await db.query('SELECT id FROM families WHERE id=$1 FOR UPDATE', [req.familyId]);
    const { rows } = await db.query('SELECT role FROM family_members WHERE family_id=$1 AND user_id=$2', [req.familyId, req.userId]);
    if (rows[0]?.role !== 'owner') throw new HttpError(403, 'Only an owner can disconnect sync');
    await db.query('DELETE FROM google_sheet_configs WHERE family_id=$1', [req.familyId]);
  });
  res.status(204).end();
});
sheetSyncRouter.post('/sync', async (req, res) => {
  try { res.json(await syncFamilySheet(req.familyId)); }
  catch (err) {
    if (err instanceof HttpError) throw err;
    console.error('Sheet sync failed', { familyId: req.familyId, message: err.message });
    throw new HttpError(502, 'Google Sheet unavailable; retry shortly');
  }
});
sheetSyncRouter.get('/imports', async (req, res) => {
  const { rows } = await pool.query(`SELECT id, sheet_id, sheet_range, row_number, raw_data, status, error, created_at
    FROM sheet_import_rows WHERE family_id=$1 ORDER BY (status='rejected') DESC, id DESC LIMIT 100`, [req.familyId]);
  res.json(rows);
});
sheetSyncRouter.post('/imports/:rowId/retry', async (req, res) => {
  res.json(await retryImportRow(req.familyId, positiveId(req.params.rowId), req.body));
});
