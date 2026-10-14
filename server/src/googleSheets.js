import crypto from 'node:crypto';
import { pool, transaction } from './db.js';
import { HttpError } from './http.js';
import { dateString, amount, text, categoryInFamily, optionalText } from './validation.js';

const TOKEN_URL = 'https://oauth2.googleapis.com/token';
const SCOPE = 'https://www.googleapis.com/auth/spreadsheets.readonly';

let cachedToken = null; // { token, expiresAt }

function base64url(obj) {
  return Buffer.from(JSON.stringify(obj)).toString('base64url');
}

// Google's service-account JWT flow (RFC 7523): sign a short-lived assertion
// with the service account's private key and exchange it for an access token.
// No googleapis/google-auth-library dependency needed for this one grant type.
async function getAccessToken() {
  if (cachedToken && cachedToken.expiresAt > Date.now() + 60_000) {
    return cachedToken.token;
  }

  const email = process.env.GOOGLE_SERVICE_ACCOUNT_EMAIL;
  const rawKey = process.env.GOOGLE_SERVICE_ACCOUNT_PRIVATE_KEY;
  if (!email || !rawKey) {
    throw new Error(
      'GOOGLE_SERVICE_ACCOUNT_EMAIL and GOOGLE_SERVICE_ACCOUNT_PRIVATE_KEY must be set to sync Google Sheets'
    );
  }
  // Env files store the PEM key as a single line with literal \n escapes.
  const privateKey = rawKey.replace(/\\n/g, '\n');

  const now = Math.floor(Date.now() / 1000);
  const signingInput = `${base64url({ alg: 'RS256', typ: 'JWT' })}.${base64url({
    iss: email,
    scope: SCOPE,
    aud: TOKEN_URL,
    iat: now,
    exp: now + 3600,
  })}`;
  const signature = crypto.sign('RSA-SHA256', Buffer.from(signingInput), privateKey).toString('base64url');
  const assertion = `${signingInput}.${signature}`;

  const res = await fetch(TOKEN_URL, {
    method: 'POST',
    signal: AbortSignal.timeout(10000),
    headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    body: new URLSearchParams({
      grant_type: 'urn:ietf:params:oauth:grant-type:jwt-bearer',
      assertion,
    }),
  });
  if (!res.ok) {
    throw new Error(`Failed to get Google access token: ${res.status} ${await res.text()}`);
  }
  const data = await res.json();
  cachedToken = { token: data.access_token, expiresAt: Date.now() + data.expires_in * 1000 };
  return cachedToken.token;
}

async function fetchSheetRows(sheetId, range, accessToken) {
  const url = `https://sheets.googleapis.com/v4/spreadsheets/${encodeURIComponent(sheetId)}/values/${encodeURIComponent(range)}`;
  const res = await fetch(url, { headers: { Authorization: `Bearer ${accessToken}` }, signal: AbortSignal.timeout(10000) });
  if (!res.ok) {
    throw new Error(`Failed to fetch Google Sheet: ${res.status} ${await res.text()}`);
  }
  const data = await res.json();
  return data.values || [];
}

// Accepts either a raw spreadsheet ID or a full share URL like
// https://docs.google.com/spreadsheets/d/<ID>/edit#gid=0
export function extractSheetId(input) {
  const trimmed = String(input).trim();
  const match = trimmed.match(/\/d\/([a-zA-Z0-9-_]+)/);
  return match ? match[1] : trimmed;
}

export function normalizeDate(value) {
  if (!value) return null;
  const trimmed = String(value).trim();
  if (!trimmed) return null;
  if (/^\d{4}-\d{2}-\d{2}$/.test(trimmed)) { try { return dateString(trimmed); } catch { return null; } }
  const parsed = new Date(trimmed);
  if (Number.isNaN(parsed.getTime())) return null;
  const y = parsed.getFullYear();
  const m = String(parsed.getMonth() + 1).padStart(2, '0');
  const d = String(parsed.getDate()).padStart(2, '0');
  return `${y}-${m}-${d}`;
}

// Sheets must remain append-only; row numbers are the source identities.
export async function syncFamilySheet(familyId, { database = pool, fetchRows, batchSize = 200 } = {}) {
  const { rows } = await database.query('SELECT * FROM google_sheet_configs WHERE family_id = $1', [familyId]);
  const config = rows[0];
  if (!config) return { imported: 0, rejected: 0 };
  const { rowCount: authorized } = await database.query('SELECT sheet_id FROM sheet_bindings WHERE sheet_id=$1 AND family_id=$2', [config.sheet_id, familyId]);
  if (!authorized) throw new HttpError(403, 'Spreadsheet is not authorized for this family');
  const values = fetchRows ? await fetchRows(config) : await fetchSheetRows(config.sheet_id,
    `'${config.sheet_range.replaceAll("'", "''")}'!A:Z`, await getAccessToken());
  const header = values[0] || [];
  const columns = Object.fromEntries(['timestamp', 'description', 'amount', 'category', 'date', 'notes'].map(name =>
    [name, header.findIndex(h => String(h).trim().toLowerCase() === name)]));
  if (columns.description < 0 || columns.amount < 0) throw new HttpError(422, 'Sheet requires Description and Amount headers');
  return transaction(async db => {
    const { rows: locked } = await db.query('SELECT * FROM google_sheet_configs WHERE family_id = $1 FOR UPDATE', [familyId]);
    const current = locked[0];
    if (!current || current.connection_token !== config.connection_token || current.revision !== config.revision || current.sheet_id !== config.sheet_id || current.sheet_range !== config.sheet_range) {
      throw new HttpError(409, 'Sheet connection changed; retry sync');
    }
    const { rowCount: stillAuthorized } = await db.query('SELECT sheet_id FROM sheet_bindings WHERE sheet_id=$1 AND family_id=$2 FOR SHARE', [config.sheet_id, familyId]);
    if (!stillAuthorized) throw new HttpError(403, 'Spreadsheet authorization changed');
    if (values.length < current.last_synced_row) throw new HttpError(409, 'Sheet rows were removed; restore the append-only source');
    const { rows: categories } = await db.query('SELECT id, name FROM categories WHERE family_id = $1', [familyId]);
    const categoryMap = new Map(categories.map(c => [c.name.toLowerCase(), c.id]));
    let imported = 0, rejected = 0, cursor = current.last_synced_row;
    const end = Math.min(values.length, cursor + batchSize);
    for (let i = cursor; i < end; i++) {
      const raw = Object.fromEntries(Object.entries(columns).map(([name, index]) => [name, index < 0 ? '' : String(values[i]?.[index] ?? '')]));
      let input, error = null;
      try {
        const numeric = raw.amount.trim().replace(/[₹,\s]/g, '');
        if (!/^\d+(?:\.\d{1,2})?$/.test(numeric)) throw new HttpError(400, 'Amount must be a positive decimal');
        const date = normalizeDate(raw.date || raw.timestamp);
        if (!date) throw new HttpError(400, 'Provide a valid Date or Timestamp');
        input = { description: text(raw.description, 'description'), amount: amount(numeric), date,
          category_id: categoryMap.get(raw.category.trim().toLowerCase()) ?? null,
          notes: raw.notes + (raw.category && !categoryMap.has(raw.category.trim().toLowerCase()) ? ` (Category: ${raw.category})` : '') };
      } catch (err) { error = err.message; }
      const { rowCount } = await db.query(`INSERT INTO sheet_import_rows
        (family_id, sheet_id, sheet_range, row_number, raw_data, status, error)
        VALUES ($1,$2,$3,$4,$5,$6,$7) ON CONFLICT DO NOTHING`,
        [familyId, current.sheet_id, current.sheet_range, i + 1, raw, error ? 'rejected' : 'imported', error]);
      if (rowCount) {
        if (error) rejected++;
        else {
          await db.query(`INSERT INTO expenses (family_id, description, amount, category_id, date, notes)
            VALUES ($1,$2,$3,$4,$5,$6)`, [familyId, input.description, input.amount, input.category_id, input.date, input.notes || null]);
          imported++;
        }
      }
      cursor = i + 1;
    }
    await db.query('UPDATE google_sheet_configs SET last_synced_row=$1, updated_at=now(), last_error=NULL WHERE family_id=$2', [cursor, familyId]);
    return { imported, rejected };
  }, database);
}

export async function retryImportRow(familyId, rowId, input, database = pool) {
  return transaction(async db => {
    const { rows } = await db.query('SELECT * FROM sheet_import_rows WHERE id=$1 AND family_id=$2 FOR UPDATE', [rowId, familyId]);
    if (!rows[0]) throw new HttpError(404, 'Import row not found');
    if (rows[0].status !== 'rejected') throw new HttpError(409, 'Row has already been imported');
    const categoryId = await categoryInFamily(db, familyId, input.category_id);
    await db.query(`INSERT INTO expenses (family_id, description, amount, category_id, date, notes)
      VALUES ($1,$2,$3,$4,$5,$6)`, [familyId, text(input.description, 'description'), amount(input.amount), categoryId,
      dateString(input.date), optionalText(input.notes)]);
    await db.query("UPDATE sheet_import_rows SET status='imported', error=NULL WHERE id=$1", [rowId]);
    return { imported: 1 };
  }, database);
}
