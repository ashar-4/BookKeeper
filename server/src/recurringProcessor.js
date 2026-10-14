import { pool, transaction } from './db.js';

import { nextDueDate } from './recurrence.js';
export { occurrenceDate, addInterval, nextDueDate } from './recurrence.js';

export async function processDueRecurringExpenses({ familyId = null, today = new Date().toISOString().slice(0, 10), database = pool, batchSize = 120 } = {}) {
  const { rows: ids } = await database.query(
    'SELECT id FROM recurring_expenses WHERE active AND ($1::integer IS NULL OR family_id = $1) ORDER BY id', [familyId]);
  let imported = 0;
  for (const { id } of ids) {
    imported += await transaction(async (db) => {
      const { rows } = await db.query('SELECT * FROM recurring_expenses WHERE id = $1 AND active FOR UPDATE', [id]);
      const rule = rows[0];
      if (!rule) return 0;
      let count = 0;
      for (let processed = 0; processed < batchSize; processed++) {
        const due = nextDueDate(rule);
        if (due > today) break;
        const { rowCount } = await db.query(`INSERT INTO recurring_occurrences (family_id, rule_id, scheduled_for)
          VALUES ($1, $2, $3) ON CONFLICT DO NOTHING`, [rule.family_id, id, due]);
        if (rowCount) {
          await db.query(`INSERT INTO expenses (family_id, description, amount, category_id, date, notes, recurring_id)
            VALUES ($1, $2, $3, $4, $5, $6, $7)`, [rule.family_id, rule.description, rule.amount, rule.category_id, due, rule.notes, id]);
          count++;
        }
        rule.last_generated_date = due;
        await db.query('UPDATE recurring_expenses SET last_generated_date = $1, version=version+1 WHERE id = $2', [due, id]);
      }
      return count;
    }, database);
  }
  return { imported };
}
