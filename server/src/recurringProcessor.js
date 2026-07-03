import { pool } from './db.js';

// Pure date-string arithmetic (no Date-object/timezone conversions) to avoid
// the local-timezone day-shift issues already documented for the `date` column.
export function addInterval(dateStr, frequency) {
  const [y, m, d] = dateStr.split('-').map(Number);

  if (frequency === 'weekly') {
    const totalDays = Date.UTC(y, m - 1, d + 7);
    const date = new Date(totalDays);
    return date.toISOString().slice(0, 10);
  }

  if (frequency === 'monthly') {
    let newMonth = m + 1;
    let newYear = y;
    if (newMonth > 12) {
      newMonth = 1;
      newYear += 1;
    }
    const lastDay = new Date(Date.UTC(newYear, newMonth, 0)).getUTCDate();
    const day = Math.min(d, lastDay);
    return `${newYear}-${String(newMonth).padStart(2, '0')}-${String(day).padStart(2, '0')}`;
  }

  if (frequency === 'yearly') {
    const newYear = y + 1;
    const lastDay = new Date(Date.UTC(newYear, m, 0)).getUTCDate();
    const day = Math.min(d, lastDay);
    return `${newYear}-${String(m).padStart(2, '0')}-${String(day).padStart(2, '0')}`;
  }

  throw new Error(`Invalid frequency: ${frequency}`);
}

export async function processDueRecurringExpenses() {
  const today = new Date().toISOString().slice(0, 10);
  const { rows: rules } = await pool.query('SELECT * FROM recurring_expenses WHERE active = true');

  for (const rule of rules) {
    let nextDue = rule.last_generated_date ? addInterval(rule.last_generated_date, rule.frequency) : rule.start_date;

    while (nextDue <= today) {
      await pool.query(
        `INSERT INTO expenses (family_id, description, amount, category_id, date, notes, recurring_id)
         VALUES ($1, $2, $3, $4, $5, $6, $7)`,
        [rule.family_id, rule.description, rule.amount, rule.category_id, nextDue, rule.notes, rule.id]
      );
      await pool.query('UPDATE recurring_expenses SET last_generated_date = $1 WHERE id = $2', [nextDue, rule.id]);
      nextDue = addInterval(nextDue, rule.frequency);
    }
  }
}
