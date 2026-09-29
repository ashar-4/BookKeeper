import pg from 'pg';

const { Pool } = pg;

// NUMERIC (1700) comes back as a string by default; expenses.amount should be a number.
pg.types.setTypeParser(1700, (val) => parseFloat(val));
// DATE (1082) comes back as a JS Date in local time by default, shifting the day; keep it as 'YYYY-MM-DD'.
pg.types.setTypeParser(1082, (val) => val);

if (!process.env.DATABASE_URL) {
  throw new Error('DATABASE_URL environment variable is required');
}

export const pool = new Pool({
  connectionString: process.env.DATABASE_URL,
  ssl: process.env.PGSSL === 'false' ? false : { rejectUnauthorized: false },
});

export async function initDb() {
  await pool.query(`
    CREATE TABLE IF NOT EXISTS users (
      id SERIAL PRIMARY KEY,
      email TEXT NOT NULL UNIQUE,
      password_hash TEXT NOT NULL,
      created_at TIMESTAMPTZ NOT NULL DEFAULT now()
    );

    CREATE TABLE IF NOT EXISTS families (
      id SERIAL PRIMARY KEY,
      user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
      name TEXT NOT NULL,
      created_at TIMESTAMPTZ NOT NULL DEFAULT now()
    );

    CREATE TABLE IF NOT EXISTS family_members (
      family_id INTEGER NOT NULL REFERENCES families(id) ON DELETE CASCADE,
      user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
      role TEXT NOT NULL CHECK (role IN ('owner', 'member')) DEFAULT 'member',
      created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
      PRIMARY KEY (family_id, user_id)
    );

    CREATE TABLE IF NOT EXISTS family_invites (
      id SERIAL PRIMARY KEY,
      family_id INTEGER NOT NULL REFERENCES families(id) ON DELETE CASCADE,
      code TEXT NOT NULL UNIQUE,
      email TEXT,
      role TEXT NOT NULL CHECK (role IN ('owner', 'member')) DEFAULT 'member',
      created_by INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
      created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
      expires_at TIMESTAMPTZ NOT NULL,
      accepted_at TIMESTAMPTZ
    );

    CREATE TABLE IF NOT EXISTS categories (
      id SERIAL PRIMARY KEY,
      family_id INTEGER NOT NULL REFERENCES families(id) ON DELETE CASCADE,
      name TEXT NOT NULL,
      color TEXT NOT NULL DEFAULT '#6b7280',
      UNIQUE(family_id, name)
    );

    CREATE TABLE IF NOT EXISTS recurring_expenses (
      id SERIAL PRIMARY KEY,
      family_id INTEGER NOT NULL REFERENCES families(id) ON DELETE CASCADE,
      description TEXT NOT NULL,
      amount NUMERIC NOT NULL,
      category_id INTEGER REFERENCES categories(id) ON DELETE SET NULL,
      frequency TEXT NOT NULL CHECK (frequency IN ('weekly', 'monthly', 'yearly')),
      start_date DATE NOT NULL,
      last_generated_date DATE,
      notes TEXT,
      active BOOLEAN NOT NULL DEFAULT true,
      created_at TIMESTAMPTZ NOT NULL DEFAULT now()
    );

    CREATE TABLE IF NOT EXISTS expenses (
      id SERIAL PRIMARY KEY,
      family_id INTEGER NOT NULL REFERENCES families(id) ON DELETE CASCADE,
      description TEXT NOT NULL,
      amount NUMERIC NOT NULL,
      category_id INTEGER REFERENCES categories(id) ON DELETE SET NULL,
      date DATE NOT NULL,
      notes TEXT,
      recurring_id INTEGER REFERENCES recurring_expenses(id) ON DELETE SET NULL,
      created_at TIMESTAMPTZ NOT NULL DEFAULT now()
    );

    CREATE TABLE IF NOT EXISTS budgets (
      id SERIAL PRIMARY KEY,
      family_id INTEGER NOT NULL REFERENCES families(id) ON DELETE CASCADE,
      category_id INTEGER NOT NULL REFERENCES categories(id) ON DELETE CASCADE,
      monthly_limit NUMERIC NOT NULL,
      created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
      UNIQUE(family_id, category_id)
    );

    CREATE TABLE IF NOT EXISTS google_sheet_configs (
      family_id INTEGER PRIMARY KEY REFERENCES families(id) ON DELETE CASCADE,
      sheet_id TEXT NOT NULL,
      sheet_range TEXT NOT NULL DEFAULT 'Form Responses 1',
      last_synced_row INTEGER NOT NULL DEFAULT 1,
      created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
      updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
    );
  `);

  // Backfill family_members for families created before the roles/invites feature existed.
  await pool.query(`
    INSERT INTO family_members (family_id, user_id, role)
    SELECT id, user_id, 'owner' FROM families
    ON CONFLICT (family_id, user_id) DO NOTHING
  `);

  // These tables predate the family_id column (they were created by an earlier
  // version of this app, before multi-tenancy existed). CREATE TABLE IF NOT EXISTS
  // above is a no-op for them, so add the missing column/constraints here.
  // Legacy rows (created before families existed) are attached to the earliest
  // family on record, since the app was single-tenant at the time they were made.
  await addFamilyIdColumn('categories', { uniqueColumns: ['family_id', 'name'], dropConstraint: 'categories_name_key' });
  await addFamilyIdColumn('expenses');
  await addFamilyIdColumn('recurring_expenses');
  await addFamilyIdColumn('budgets', { uniqueColumns: ['family_id', 'category_id'], dropConstraint: 'budgets_category_id_key' });
}

async function addFamilyIdColumn(table, { uniqueColumns, dropConstraint } = {}) {
  const { rows } = await pool.query(
    `SELECT column_name FROM information_schema.columns WHERE table_name = $1 AND column_name = 'family_id'`,
    [table]
  );
  if (rows.length > 0) return;

  if (dropConstraint) {
    await pool.query(`ALTER TABLE ${table} DROP CONSTRAINT IF EXISTS ${dropConstraint}`);
  }

  const { rows: earliestFamily } = await pool.query('SELECT id FROM families ORDER BY id ASC LIMIT 1');
  const defaultFamilyId = earliestFamily[0]?.id;

  if (defaultFamilyId) {
    await pool.query(`ALTER TABLE ${table} ADD COLUMN family_id INTEGER REFERENCES families(id) ON DELETE CASCADE`);
    await pool.query(`UPDATE ${table} SET family_id = $1 WHERE family_id IS NULL`, [defaultFamilyId]);
    await pool.query(`ALTER TABLE ${table} ALTER COLUMN family_id SET NOT NULL`);
  } else {
    // No families exist yet, so there can't be any legacy rows to backfill either.
    await pool.query(
      `ALTER TABLE ${table} ADD COLUMN family_id INTEGER NOT NULL REFERENCES families(id) ON DELETE CASCADE`
    );
  }

  if (uniqueColumns) {
    await pool.query(
      `ALTER TABLE ${table} ADD CONSTRAINT ${table}_${uniqueColumns.join('_')}_key UNIQUE(${uniqueColumns.join(', ')})`
    );
  }
}
