import express from 'express';
import cookieParser from 'cookie-parser';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { initDb, pool } from './db.js';
import { expensesRouter } from './routes/expenses.js';
import { categoriesRouter } from './routes/categories.js';
import { recurringRouter } from './routes/recurring.js';
import { budgetsRouter } from './routes/budgets.js';
import { familiesRouter } from './routes/families.js';
import { invitesRouter, familyInvitesRouter } from './routes/invites.js';
import { sheetSyncRouter } from './routes/sheetSync.js';
import { requireAuth, signup, signin, logout, authStatus } from './auth.js';
import { processDueRecurringExpenses } from './recurringProcessor.js';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const app = express();
const PORT = process.env.PORT || 4000;

if (process.env.NODE_ENV === 'production') {
  if (!process.env.SESSION_SECRET) {
    throw new Error('SESSION_SECRET must be set in production');
  }
  if (!process.env.APP_PASSWORD) {
    console.warn('WARNING: APP_PASSWORD is not set — the app is publicly accessible with no login.');
  }
}

app.use(express.json());
app.use(cookieParser());

app.get('/api/health', (req, res) => res.json({ ok: true }));
app.get('/api/auth/status', authStatus);
app.post('/api/auth/signup', signup);
app.post('/api/auth/signin', signin);
app.post('/api/auth/logout', logout);

app.use('/api/families/:id/invites', requireAuth, familyInvitesRouter);
app.use('/api/families', requireAuth, familiesRouter);
app.use('/api/invites', requireAuth, invitesRouter);

// Middleware to validate family membership for data routes
const requireFamilyAccess = async (req, res, next) => {
  const familyId = req.params.familyId;
  if (!familyId) {
    return res.status(400).json({ error: 'familyId is required' });
  }
  // Verify user is a member (owner or regular member) of this family
  const { rows } = await pool.query(
    'SELECT role FROM family_members WHERE family_id = $1 AND user_id = $2',
    [familyId, req.userId]
  );
  if (rows.length === 0) {
    return res.status(403).json({ error: 'Access denied' });
  }
  req.familyId = Number(familyId);
  req.familyRole = rows[0].role;
  next();
};

app.use('/api/families/:familyId/expenses', requireAuth, requireFamilyAccess, expensesRouter);
app.use('/api/families/:familyId/categories', requireAuth, requireFamilyAccess, categoriesRouter);
app.use('/api/families/:familyId/recurring', requireAuth, requireFamilyAccess, recurringRouter);
app.use('/api/families/:familyId/budgets', requireAuth, requireFamilyAccess, budgetsRouter);
app.use('/api/families/:familyId/sheet-sync', requireAuth, requireFamilyAccess, sheetSyncRouter);

if (process.env.NODE_ENV === 'production') {
  const clientDist = path.join(__dirname, '..', 'public');
  app.use(express.static(clientDist));
  app.get(/^(?!\/api).*/, (req, res) => res.sendFile(path.join(clientDist, 'index.html')));
}

// Express 4 doesn't catch rejected promises from async route handlers, and Node
// terminates the process on an unhandled rejection by default — turning one bad
// query into a full outage. Log it and let the single request fail instead.
process.on('unhandledRejection', (err) => {
  console.error('Unhandled rejection in request handler:', err);
});

await initDb();
await processDueRecurringExpenses();

app.listen(PORT, () => {
  console.log(`Expense tracker API running on http://localhost:${PORT}`);
});
