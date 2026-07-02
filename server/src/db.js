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
    CREATE TABLE IF NOT EXISTS categories (
      id SERIAL PRIMARY KEY,
      name TEXT NOT NULL UNIQUE,
      color TEXT NOT NULL DEFAULT '#6b7280'
    );

    CREATE TABLE IF NOT EXISTS recurring_expenses (
      id SERIAL PRIMARY KEY,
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
      description TEXT NOT NULL,
      amount NUMERIC NOT NULL,
      category_id INTEGER REFERENCES categories(id) ON DELETE SET NULL,
      date DATE NOT NULL,
      notes TEXT,
      recurring_id INTEGER REFERENCES recurring_expenses(id) ON DELETE SET NULL,
      created_at TIMESTAMPTZ NOT NULL DEFAULT now()
    );

    ALTER TABLE expenses ADD COLUMN IF NOT EXISTS recurring_id INTEGER REFERENCES recurring_expenses(id) ON DELETE SET NULL;

    CREATE TABLE IF NOT EXISTS budgets (
      id SERIAL PRIMARY KEY,
      category_id INTEGER NOT NULL REFERENCES categories(id) ON DELETE CASCADE UNIQUE,
      monthly_limit NUMERIC NOT NULL,
      created_at TIMESTAMPTZ NOT NULL DEFAULT now()
    );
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

  const { rows } = await pool.query('SELECT COUNT(*)::int AS count FROM categories');
  if (rows[0].count === 0) {
    for (const c of defaultCategories) {
      await pool.query('INSERT INTO categories (name, color) VALUES ($1, $2)', [c.name, c.color]);
    }
  }
}
