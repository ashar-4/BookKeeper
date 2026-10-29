import assert from 'node:assert/strict';
import { once } from 'node:events';
import test from 'node:test';
import express from 'express';

// Every query is stubbed. This test cannot connect to the application's database.
process.env.DATABASE_URL = 'postgres://expense_test:expense_test@127.0.0.1:1/expense_test';
process.env.PGSSL = 'false';
const { pool } = await import('../src/db.js');
const { expensesRouter } = await import('../src/routes/expenses.js');
const { errorHandler } = await import('../src/http.js');

test('single-expense reads use the authorized family and return the current version', async (t) => {
  const originalQuery = pool.query;
  const queries = [];
  let queryResult = async () => { throw new Error('Unexpected database query'); };
  pool.query = async (...args) => {
    queries.push(args);
    return queryResult(...args);
  };
  t.after(async () => {
    pool.query = originalQuery;
    await pool.end();
  });

  const app = express();
  app.use('/expenses', (req, _res, next) => {
    // The real app supplies this after authentication and family membership checks.
    req.familyId = 11;
    next();
  }, expensesRouter);
  app.use(errorHandler);
  const server = app.listen(0, '127.0.0.1');
  await once(server, 'listening');
  t.after(() => new Promise((resolve, reject) => {
    server.close((error) => error ? reject(error) : resolve());
    server.closeIdleConnections();
  }));
  const url = `http://127.0.0.1:${server.address().port}/expenses`;
  const read = (path) => fetch(`${url}/${path}`, { signal: AbortSignal.timeout(3000) });
  const expense = {
    id: 7, family_id: 11, description: 'Fixture expense', amount: 12.50,
    date: '2026-10-29', category_id: 2, category_name: 'Food', category_color: '#6b7280',
    notes: null, version: 3,
  };

  await t.test('returns the complete current record with a family-scoped category join', async () => {
    queryResult = async (sql, values) => {
      assert.match(sql, /LEFT JOIN categories c ON c.id=e.category_id AND c.family_id=e.family_id/);
      assert.match(sql, /WHERE e.id=\$1 AND e.family_id=\$2/);
      assert.deepEqual(values, [7, 11]);
      return { rows: [expense] };
    };

    const response = await read('7');

    assert.equal(response.status, 200);
    assert.deepEqual(await response.json(), expense);
    assert.equal(queries.length, 1);
  });

  await t.test('query parameters cannot replace the authorized family', async () => {
    queryResult = async (_sql, values) => {
      assert.deepEqual(values, [7, 11]);
      return { rows: [expense] };
    };

    const response = await read('7?family_id=99&familyId=99');

    assert.equal(response.status, 200);
    assert.equal((await response.json()).family_id, 11);
  });

  await t.test('absent and foreign-family IDs have the same safe 404 response', async () => {
    queryResult = async (sql, values) => {
      assert.match(sql, /WHERE e.id=\$1 AND e.family_id=\$2/);
      assert.equal(values[1], 11);
      // No row is visible in family 11, regardless of existence elsewhere.
      return { rows: [] };
    };
    for (const id of [8, 999]) {
      const response = await read(String(id));
      assert.equal(response.status, 404);
      assert.deepEqual(await response.json(), { error: 'Expense not found' });
    }
  });

  await t.test('invalid IDs fail validation before querying', async () => {
    const before = queries.length;
    for (const id of ['0', '-1', '1.5', 'not-an-id', '9007199254740992']) {
      const response = await read(id);
      assert.equal(response.status, 400);
      assert.equal(typeof (await response.json()).error, 'string');
    }
    assert.equal(queries.length, before);
  });

  await t.test('the summary route retains precedence over the record route', async () => {
    queryResult = async (sql, values) => {
      assert.match(sql, /GROUP BY/);
      assert.deepEqual(values, [11]);
      return { rows: [] };
    };

    const response = await read('summary');

    assert.equal(response.status, 200);
    assert.deepEqual(await response.json(), []);
  });
});
