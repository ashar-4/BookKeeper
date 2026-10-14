import express from 'express';
import cookieParser from 'cookie-parser';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { initDb, pool } from './db.js';
import { expensesRouter } from './routes/expenses.js';
import { categoriesRouter } from './routes/categories.js';
import { recurringRouter } from './routes/recurring.js';
import { budgetsRouter } from './routes/budgets.js';
import { familiesRouter, requireFamilyMember } from './routes/families.js';
import { invitesRouter, familyInvitesRouter } from './routes/invites.js';
import { sheetSyncRouter } from './routes/sheetSync.js';
import { requireAuth, signup, signin, logout, authStatus } from './auth.js';
import { asyncHandler, errorHandler, HttpError } from './http.js';
import { startWorker } from './worker.js';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
export function createApp() {
  const app = express();

  if (process.env.NODE_ENV === 'production') {
    if (!process.env.SESSION_SECRET) {
      throw new Error('SESSION_SECRET must be set in production');
    }
  }

  app.use(express.json());
  app.use((req,res,next)=>{
    if (['POST','PUT','PATCH'].includes(req.method) && (req.body == null || typeof req.body !== 'object' || Array.isArray(req.body))) return next(new HttpError(400,'JSON object body required'));
    next();
  });
  app.use(cookieParser());

  app.get('/api/health', asyncHandler(async (req, res) => { await pool.query('SELECT 1'); res.json({ ok: true }); }));
  app.get('/api/auth/status', asyncHandler(authStatus));
  app.post('/api/auth/signup', asyncHandler(signup));
  app.post('/api/auth/signin', asyncHandler(signin));
  app.post('/api/auth/logout', asyncHandler(logout));

  app.use('/api/families/:id/invites', requireAuth, familyInvitesRouter);
  app.use('/api/families', requireAuth, familiesRouter);
  app.use('/api/invites', requireAuth, invitesRouter);

  app.use('/api/families/:familyId/expenses', requireAuth, asyncHandler(requireFamilyMember), expensesRouter);
  app.use('/api/families/:familyId/categories', requireAuth, asyncHandler(requireFamilyMember), categoriesRouter);
  app.use('/api/families/:familyId/recurring', requireAuth, asyncHandler(requireFamilyMember), recurringRouter);
  app.use('/api/families/:familyId/budgets', requireAuth, asyncHandler(requireFamilyMember), budgetsRouter);
  app.use('/api/families/:familyId/sheet-sync', requireAuth, asyncHandler(requireFamilyMember), sheetSyncRouter);

  if (process.env.NODE_ENV === 'production') {
    const clientDist = path.join(__dirname, '..', 'public');
    app.use(express.static(clientDist));
    app.get(/^(?!\/api).*/, (req, res) => res.sendFile(path.join(clientDist, 'index.html')));
  }

  app.use('/api', (req,res)=>res.status(404).json({ error: 'API route not found' }));
  app.use(errorHandler);

  return app;
}

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  await initDb();
  // Administrator-managed bindings: { "spreadsheet-id": familyId }. Existing
  // connections are migrated once; end users cannot authorize arbitrary sheets.
  const bindings=JSON.parse(process.env.GOOGLE_SHEET_BINDINGS || '{}');
  for (const [sheetId,familyId] of Object.entries(bindings)) {
    await pool.query('INSERT INTO sheet_bindings(sheet_id,family_id) VALUES ($1,$2) ON CONFLICT(sheet_id) DO UPDATE SET family_id=$2', [sheetId,familyId]);
  }
  const PORT = process.env.PORT || 4000;
  const server=createApp().listen(PORT,()=>console.log(`Expense tracker API listening on ${PORT}`));
  const stopWorker=startWorker();
  const shutdown=async()=>{
    await Promise.all([stopWorker(), new Promise(resolve=>server.close(resolve))]);
    await pool.end();
  };
  process.once('SIGTERM',shutdown);
  process.once('SIGINT',shutdown);
}
