// Requires PostgreSQL 15+ for composite foreign keys with selective SET NULL.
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
  ssl: process.env.PGSSL === 'false' ? false : { rejectUnauthorized: true },
  connectionTimeoutMillis: 5000,
  statement_timeout: 15000,
  idle_in_transaction_session_timeout: 15000,
});

export async function transaction(work, database = pool) {
  const client = await database.connect();
  try {
    await client.query('BEGIN');
    const result = await work(client);
    await client.query('COMMIT');
    return result;
  } catch (err) {
    await client.query('ROLLBACK');
    throw err;
  } finally { client.release(); }
}

export async function initDb(database = pool) {
  return transaction(async (db) => {
    await db.query("SELECT pg_advisory_xact_lock(73428001)");
    const { rows: membership } = await db.query("SELECT to_regclass('family_members') IS NULL AS missing");
    await db.query(`CREATE TABLE IF NOT EXISTS schema_migrations (version INTEGER PRIMARY KEY, applied_at TIMESTAMPTZ NOT NULL DEFAULT now())`);
    await db.query(`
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

    const { rows: applied } = await db.query('SELECT version FROM schema_migrations');
    const versions = new Set(applied.map((row) => row.version));
    if (!versions.has(1)) {
      // Backfill only families with no membership history; never resurrect a removed creator.
      if (membership[0].missing) await db.query(`INSERT INTO family_members (family_id, user_id, role)
        SELECT id, user_id, 'owner' FROM families f
        WHERE NOT EXISTS (SELECT 1 FROM family_members m WHERE m.family_id = f.id)
        ON CONFLICT DO NOTHING`);
      await addFamilyIdColumn(db, 'categories', { uniqueColumns: ['family_id', 'name'], dropConstraint: 'categories_name_key' });
      await addFamilyIdColumn(db, 'expenses');
      await addFamilyIdColumn(db, 'recurring_expenses');
      await addFamilyIdColumn(db, 'budgets', { uniqueColumns: ['family_id', 'category_id'], dropConstraint: 'budgets_category_id_key' });
      await db.query('INSERT INTO schema_migrations (version) VALUES (1)');
    }
    if (!versions.has(2)) {
      await db.query(`
        ALTER TABLE categories ADD CONSTRAINT categories_family_id_id_key UNIQUE (family_id, id);
        ALTER TABLE recurring_expenses ADD CONSTRAINT recurring_family_id_id_key UNIQUE (family_id, id);
        ALTER TABLE expenses DROP CONSTRAINT IF EXISTS expenses_category_id_fkey;
        ALTER TABLE recurring_expenses DROP CONSTRAINT IF EXISTS recurring_expenses_category_id_fkey;
        ALTER TABLE budgets DROP CONSTRAINT IF EXISTS budgets_category_id_fkey;
        ALTER TABLE expenses ADD CONSTRAINT expenses_family_category_fk FOREIGN KEY (family_id, category_id)
          REFERENCES categories(family_id, id) ON DELETE SET NULL (category_id);
        ALTER TABLE recurring_expenses ADD CONSTRAINT recurring_family_category_fk FOREIGN KEY (family_id, category_id)
          REFERENCES categories(family_id, id) ON DELETE SET NULL (category_id);
        ALTER TABLE budgets ADD CONSTRAINT budgets_family_category_fk FOREIGN KEY (family_id, category_id)
          REFERENCES categories(family_id, id) ON DELETE CASCADE;
        ALTER TABLE expenses DROP CONSTRAINT IF EXISTS expenses_recurring_id_fkey;
        ALTER TABLE expenses ADD CONSTRAINT expenses_family_recurring_fk FOREIGN KEY (family_id, recurring_id)
          REFERENCES recurring_expenses(family_id, id) ON DELETE SET NULL (recurring_id);
        ALTER TABLE expenses ADD COLUMN version INTEGER NOT NULL DEFAULT 1;
        ALTER TABLE recurring_expenses ADD COLUMN version INTEGER NOT NULL DEFAULT 1;
        CREATE TABLE recurring_occurrences (
          family_id INTEGER NOT NULL REFERENCES families(id) ON DELETE CASCADE,
          rule_id INTEGER NOT NULL,
          scheduled_for DATE NOT NULL,
          PRIMARY KEY(rule_id, scheduled_for),
          FOREIGN KEY(family_id, rule_id) REFERENCES recurring_expenses(family_id, id) ON DELETE CASCADE
        );
        INSERT INTO recurring_occurrences (family_id, rule_id, scheduled_for)
          SELECT family_id, recurring_id, date FROM expenses WHERE recurring_id IS NOT NULL ON CONFLICT DO NOTHING;
        CREATE TABLE sheet_import_rows (
          id SERIAL PRIMARY KEY,
          family_id INTEGER NOT NULL REFERENCES families(id) ON DELETE CASCADE,
          sheet_id TEXT NOT NULL,
          sheet_range TEXT NOT NULL,
          row_number INTEGER NOT NULL,
          raw_data JSONB NOT NULL,
          status TEXT NOT NULL CHECK (status IN ('imported', 'rejected', 'legacy')),
          error TEXT,
          created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
          UNIQUE(family_id, sheet_id, sheet_range, row_number)
        );
        INSERT INTO sheet_import_rows(family_id,sheet_id,sheet_range,row_number,raw_data,status)
          SELECT family_id,sheet_id,sheet_range,row_number,'{}'::jsonb,'legacy'
          FROM google_sheet_configs CROSS JOIN LATERAL generate_series(2,last_synced_row) AS row_number;
        CREATE TABLE expense_requests (
          family_id INTEGER NOT NULL REFERENCES families(id) ON DELETE CASCADE,
          key TEXT NOT NULL,
          request_hash TEXT NOT NULL,
          response JSONB NOT NULL,
          PRIMARY KEY(family_id,key)
        );
        CREATE TABLE sheet_bindings (
          sheet_id TEXT PRIMARY KEY,
          family_id INTEGER NOT NULL REFERENCES families(id) ON DELETE CASCADE
        );
        INSERT INTO sheet_bindings (sheet_id, family_id) SELECT sheet_id, family_id FROM google_sheet_configs;
        ALTER TABLE sheet_bindings ADD CONSTRAINT sheet_bindings_family_sheet_key UNIQUE(family_id,sheet_id);
        ALTER TABLE google_sheet_configs ADD CONSTRAINT configs_authorized_sheet_fk FOREIGN KEY(family_id,sheet_id)
          REFERENCES sheet_bindings(family_id,sheet_id);
        ALTER TABLE google_sheet_configs ADD COLUMN revision INTEGER NOT NULL DEFAULT 1;
        ALTER TABLE google_sheet_configs ADD COLUMN connection_token TEXT NOT NULL DEFAULT md5(random()::text || clock_timestamp()::text);
        ALTER TABLE google_sheet_configs ADD COLUMN last_error TEXT;
        CREATE INDEX expenses_family_date_id_idx ON expenses(family_id, date DESC, id DESC);
        CREATE INDEX expenses_family_category_date_idx ON expenses(family_id, category_id, date);
        CREATE INDEX members_user_family_idx ON family_members(user_id, family_id);
        CREATE INDEX recurring_active_family_idx ON recurring_expenses(family_id, id) WHERE active;
        INSERT INTO schema_migrations (version) VALUES (2);
      `);
    }
  }, database);
}

async function addFamilyIdColumn(db, table, { uniqueColumns, dropConstraint } = {}) {
  await db.query(`ALTER TABLE ${table} ADD COLUMN IF NOT EXISTS family_id INTEGER REFERENCES families(id) ON DELETE CASCADE`);
  const { rows: missing } = await db.query(`SELECT count(*)::integer AS count FROM ${table} WHERE family_id IS NULL`);
  if (missing[0].count) {
    const { rows: families } = await db.query('SELECT id FROM families ORDER BY id');
    if (families.length !== 1) throw new Error(`Legacy ${table} ownership is ambiguous; assign family_id explicitly before migration`);
    await db.query(`UPDATE ${table} SET family_id=$1 WHERE family_id IS NULL`, [families[0].id]);
  }
  await db.query(`ALTER TABLE ${table} ALTER COLUMN family_id SET NOT NULL`);
  if (dropConstraint) await db.query(`ALTER TABLE ${table} DROP CONSTRAINT IF EXISTS ${dropConstraint}`);
  if (uniqueColumns) {
    const name = `${table}_${uniqueColumns.join('_')}_key`;
    const { rowCount } = await db.query('SELECT 1 FROM pg_constraint WHERE conrelid=$1::regclass AND conname=$2', [table,name]);
    if (!rowCount) await db.query(`ALTER TABLE ${table} ADD CONSTRAINT ${name} UNIQUE(${uniqueColumns.join(',')})`);
  }
}
