import express from 'express';
import cookieParser from 'cookie-parser';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { initDb } from './db.js';
import { expensesRouter } from './routes/expenses.js';
import { categoriesRouter } from './routes/categories.js';
import { recurringRouter } from './routes/recurring.js';
import { budgetsRouter } from './routes/budgets.js';
import { requireAuth, login, logout, authStatus } from './auth.js';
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
app.post('/api/auth/login', login);
app.post('/api/auth/logout', logout);

app.use('/api/expenses', requireAuth, expensesRouter);
app.use('/api/categories', requireAuth, categoriesRouter);
app.use('/api/recurring', requireAuth, recurringRouter);
app.use('/api/budgets', requireAuth, budgetsRouter);

if (process.env.NODE_ENV === 'production') {
  const clientDist = path.join(__dirname, '..', 'public');
  app.use(express.static(clientDist));
  app.get(/^(?!\/api).*/, (req, res) => res.sendFile(path.join(clientDist, 'index.html')));
}

await initDb();
await processDueRecurringExpenses();

app.listen(PORT, () => {
  console.log(`Expense tracker API running on http://localhost:${PORT}`);
});
