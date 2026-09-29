import crypto from 'node:crypto';
import { pool } from './db.js';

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
  const res = await fetch(url, { headers: { Authorization: `Bearer ${accessToken}` } });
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

function normalizeDate(value) {
  if (!value) return null;
  const trimmed = String(value).trim();
  if (!trimmed) return null;
  if (/^\d{4}-\d{2}-\d{2}$/.test(trimmed)) return trimmed;
  const parsed = new Date(trimmed);
  if (Number.isNaN(parsed.getTime())) return null;
  const y = parsed.getFullYear();
  const m = String(parsed.getMonth() + 1).padStart(2, '0');
  const d = String(parsed.getDate()).padStart(2, '0');
  return `${y}-${m}-${d}`;
}

// Imports any Google Form responses appended to the family's linked sheet
// since the last sync. Columns are matched by header name (row 1), not
// position, since Form Builder lets questions be reordered freely.
export async function syncFamilySheet(familyId) {
  const { rows } = await pool.query('SELECT * FROM google_sheet_configs WHERE family_id = $1', [familyId]);
  const config = rows[0];
  if (!config) return { imported: 0 };

  const accessToken = await getAccessToken();
  const values = await fetchSheetRows(config.sheet_id, `${config.sheet_range}!A:Z`, accessToken);

  const totalRows = values.length; // includes the header row
  if (totalRows <= config.last_synced_row) {
    return { imported: 0 };
  }

  const header = values[0] || [];
  const colIndex = (name) => header.findIndex((h) => String(h ?? '').trim().toLowerCase() === name);
  const idx = {
    timestamp: colIndex('timestamp'),
    description: colIndex('description'),
    amount: colIndex('amount'),
    category: colIndex('category'),
    date: colIndex('date'),
    notes: colIndex('notes'),
  };

  const { rows: categoryRows } = await pool.query('SELECT id, name FROM categories WHERE family_id = $1', [
    familyId,
  ]);
  const categoryByName = new Map(categoryRows.map((c) => [c.name.toLowerCase(), c.id]));

  let imported = 0;
  let lastRow = config.last_synced_row;
  for (let i = config.last_synced_row; i < totalRows; i++) {
    const rowNumber = i + 1; // sheet rows are 1-indexed
    const row = values[i];
    const timestamp = idx.timestamp !== -1 ? row[idx.timestamp] : undefined;
    const description = idx.description !== -1 ? row[idx.description] : undefined;
    const amountRaw = idx.amount !== -1 ? row[idx.amount] : undefined;
    const categoryName = idx.category !== -1 ? row[idx.category] : undefined;
    const dateRaw = idx.date !== -1 ? row[idx.date] : undefined;
    const notesRaw = idx.notes !== -1 ? row[idx.notes] : undefined;
    lastRow = rowNumber;

    if (!description || !description.trim()) continue;
    const amount = parseFloat(String(amountRaw ?? '').replace(/[^0-9.-]/g, ''));
    if (!Number.isFinite(amount) || amount <= 0) continue;

    const date = normalizeDate(dateRaw) || normalizeDate(timestamp) || new Date().toISOString().slice(0, 10);
    const categoryId = categoryName ? categoryByName.get(categoryName.trim().toLowerCase()) ?? null : null;
    let notes = notesRaw ? notesRaw.trim() : '';
    if (categoryName && categoryId === null) {
      notes = notes ? `${notes} (Category: ${categoryName.trim()})` : `Category: ${categoryName.trim()}`;
    }

    await pool.query(
      `INSERT INTO expenses (family_id, description, amount, category_id, date, notes) VALUES ($1, $2, $3, $4, $5, $6)`,
      [familyId, description.trim(), amount, categoryId, date, notes || null]
    );
    imported++;
  }

  if (lastRow !== config.last_synced_row) {
    await pool.query('UPDATE google_sheet_configs SET last_synced_row = $1, updated_at = now() WHERE family_id = $2', [
      lastRow,
      familyId,
    ]);
  }

  return { imported };
}
