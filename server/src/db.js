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
  `);

  // Backfill family_members for families created before the roles/invites feature existed.
  await pool.query(`
    INSERT INTO family_members (family_id, user_id, role)
    SELECT id, user_id, 'owner' FROM families
    ON CONFLICT (family_id, user_id) DO NOTHING
  `);

  const defaultCategories = [
    { name: 'Rent', color: '#8b5cf6' },
    { name: 'Grocery', color: '#10b981' },
    { name: 'Food', color: '#f97316' },
    { name: 'Transport', color: '#3b82f6' },
    { name: 'Home Essentials', color: '#f59e0b' },
    { name: 'Utilities', color: '#06b6d4' },
    { name: 'Entertainment', color: '#ec4899' },
    { name: 'Medical', color: '#ef4444' },
    { name: 'Shopping', color: '#eab308' },
    { name: 'Puja', color: '#d946ef' },
    { name: 'Travel', color: '#14b8a6' },
    { name: 'Gifts', color: '#f43f5e' },
    { name: 'Others', color: '#6b7280' },
  ];
}
