import { HttpError } from './http.js';

export function positiveId(value, name = 'id') {
  const number = Number(value);
  if (!Number.isSafeInteger(number) || number <= 0) throw new HttpError(400, `${name} must be a positive integer`);
  return number;
}
export function dateString(value, name = 'date') {
  if (typeof value !== 'string' || !/^\d{4}-\d{2}-\d{2}$/.test(value)) throw new HttpError(400, `${name} must be YYYY-MM-DD`);
  const date = new Date(`${value}T00:00:00Z`);
  if (!Number.isFinite(date.getTime()) || date.toISOString().slice(0, 10) !== value) throw new HttpError(400, `${name} is invalid`);
  return value;
}
export function text(value, name) {
  if (typeof value !== 'string' || !value.trim() || value.length > 1000) throw new HttpError(400, `${name} is required (maximum 1000 characters)`);
  return value.trim();
}
export function amount(value, name = 'amount') {
  if (!['number', 'string'].includes(typeof value) || String(value).trim() === '') throw new HttpError(400, `${name} is required`);
  const number = Number(value);
  if (!Number.isFinite(number) || number <= 0 || number > 1e10 || Math.abs(number * 100 - Math.round(number * 100)) > 0.001) throw new HttpError(400, `${name} must be positive with at most two decimal places`);
  return number;
}
export async function categoryInFamily(db, familyId, categoryId) {
  if (categoryId == null || categoryId === '') return null;
  const id = positiveId(categoryId, 'category_id');
  const { rowCount } = await db.query('SELECT id FROM categories WHERE id = $1 AND family_id = $2', [id, familyId]);
  if (!rowCount) throw new HttpError(400, 'Category is unavailable in this family');
  return id;
}
export function monthBounds(month = new Date().toISOString().slice(0, 7)) {
  if (typeof month !== 'string' || !/^\d{4}-(0[1-9]|1[0-2])$/.test(month)) throw new HttpError(400, 'month must be YYYY-MM');
  const start = dateString(`${month}-01`);
  const end = new Date(`${start}T00:00:00Z`);
  end.setUTCMonth(end.getUTCMonth() + 1);
  return [start, end.toISOString().slice(0, 10)];
}

export function optionalText(value, name = 'notes') {
  if (value == null || value === '') return null;
  if (typeof value !== 'string' || value.length > 4000) throw new HttpError(400, `${name} must be text (maximum 4000 characters)`);
  return value;
}
