import { pool } from './db.js';
import { processDueRecurringExpenses } from './recurringProcessor.js';
import { syncFamilySheet } from './googleSheets.js';

// Checkpoints and ledgers live in PostgreSQL, so every tick is safe to retry
// after a restart or when multiple web instances are running. Work is bounded
// to 120 occurrences per rule and 200 source rows per Sheet per tick.
export function startWorker({ intervalMs = 60000 } = {}) {
  let running = false;
  let stopped = false;
  let pending = Promise.resolve();
  const tick = () => {
    if (running || stopped) return pending;
    running = true;
    pending = (async () => {
      const { rows: families } = await pool.query('SELECT DISTINCT family_id FROM recurring_expenses WHERE active ORDER BY family_id');
      for (const { family_id } of families) {
        if (stopped) break;
        try { await processDueRecurringExpenses({ familyId: family_id }); }
        catch (err) { console.error('Recurring worker failed', { familyId: family_id, message: err.message }); }
      }
      const { rows } = await pool.query('SELECT family_id FROM google_sheet_configs ORDER BY family_id');
      for (const { family_id } of rows) {
        if (stopped) break;
        try { await syncFamilySheet(family_id); }
        catch (err) {
          console.error('Sheet worker failed', { familyId: family_id, message: err.message });
          await pool.query('UPDATE google_sheet_configs SET last_error=$1 WHERE family_id=$2', ['Sync failed; use Sync now to retry', family_id]);
        }
      }
    })().catch(err => console.error('Worker failed', err.message)).finally(() => { running = false; });
    return pending;
  };
  const timer = setInterval(tick, intervalMs);
  timer.unref();
  void tick();
  return async () => { stopped = true; clearInterval(timer); await pending; };
}
