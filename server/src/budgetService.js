import { pool, transaction } from './db.js';
import { nextDueDate } from './recurrence.js';
import { monthBounds } from './validation.js';

export async function getBudgets(familyId, { month, database = pool } = {}) {
  return transaction(async db => {
  await db.query('SET TRANSACTION ISOLATION LEVEL REPEATABLE READ READ ONLY');
  const [start, end] = monthBounds(month);
  const { rows: budgets } = await db.query(`WITH spending AS (
    SELECT category_id, SUM(amount) AS spent FROM expenses WHERE family_id=$1 AND date >= $2 AND date < $3 GROUP BY category_id
  ) SELECT b.*, c.name AS category_name,c.color AS category_color,COALESCE(s.spent,0) AS spent
    FROM budgets b JOIN categories c ON c.id=b.category_id AND c.family_id=b.family_id
    LEFT JOIN spending s ON s.category_id=b.category_id WHERE b.family_id=$1 ORDER BY c.name`, [familyId,start,end]);
  const { rows: rules } = await db.query('SELECT * FROM recurring_expenses WHERE family_id=$1 AND active', [familyId]);
  const upcoming = new Map();
  for (const original of rules) {
    const rule = { ...original };
    // Skip old backlog arithmetically; only project occurrences in the requested month.
    if (!rule.last_generated_date || rule.last_generated_date < start) {
      const before = new Date(`${start}T00:00:00Z`); before.setUTCDate(before.getUTCDate()-1);
      const marker = before.toISOString().slice(0,10);
      if (rule.start_date < start) rule.last_generated_date = marker;
    }
    for (let i=0; i<32; i++) {
      const due=nextDueDate(rule);
      if (due >= end) break;
      if (due >= start) upcoming.set(rule.category_id,(upcoming.get(rule.category_id)||0)+rule.amount);
      rule.last_generated_date=due;
    }
  }
  return budgets.map(b => {
    const planned=Math.round((upcoming.get(b.category_id)||0)*100)/100;
    const projected=Math.round((b.spent+planned)*100)/100;
    return { ...b, upcoming:planned, projected, alert:b.spent >= b.monthly_limit ? 'over' : projected >= b.monthly_limit ? 'forecast_over' : b.spent >= b.monthly_limit*0.8 ? 'warning' : 'ok' };
  });
  }, database);
}
