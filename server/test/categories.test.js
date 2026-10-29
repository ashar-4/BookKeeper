import assert from 'node:assert/strict';
import { once } from 'node:events';
import test from 'node:test';
import express from 'express';

// The route uses a stubbed pool; never connect to the application's database.
process.env.DATABASE_URL = 'postgres://category_test:category_test@127.0.0.1:1/category_test';
process.env.PGSSL = 'false';
const { pool } = await import('../src/db.js');
const { categoriesRouter } = await import('../src/routes/categories.js');
const { errorHandler } = await import('../src/http.js');

test('category creation validates input and uses the authorized family', async (t) => {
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
  app.use(express.json());
  // Family authorization middleware supplies this value in the real app.
  app.use('/categories', (req, _res, next) => {
    req.familyId = 11;
    next();
  }, categoriesRouter);
  app.use(errorHandler);
  const server = app.listen(0, '127.0.0.1');
  await once(server, 'listening');
  t.after(() => new Promise((resolve, reject) => {
    server.close((error) => error ? reject(error) : resolve());
    server.closeIdleConnections();
  }));
  const url = `http://127.0.0.1:${server.address().port}/categories`;
  const create = (body) => fetch(url, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
  });

  await t.test('invalid names return 400 before querying the database', async () => {
    for (const name of [undefined, null, 12, '', ' \t\n ', 'x'.repeat(1001)]) {
      const response = await create({ name });
      assert.equal(response.status, 400);
      assert.equal(typeof (await response.json()).error, 'string');
    }
    assert.equal(queries.length, 0);
  });

  await t.test('valid names are trimmed and body family IDs cannot override authorization', async () => {
    queryResult = async (sql, values) => {
      assert.match(sql, /INSERT INTO categories/);
      assert.deepEqual(values, [11, 'Groceries', '#6b7280']);
      return { rows: [{ id: 7, family_id: 11, name: 'Groceries', color: '#6b7280' }] };
    };
    const response = await create({ name: '  Groceries  ', family_id: 999, familyId: 999 });
    assert.equal(response.status, 201);
    assert.deepEqual(await response.json(), {
      id: 7, family_id: 11, name: 'Groceries', color: '#6b7280',
    });
    assert.equal(queries.length, 1);
  });

  await t.test('duplicate names preserve the existing 400 response', async () => {
    queryResult = async () => { throw Object.assign(new Error('duplicate'), { code: '23505' }); };
    const response = await create({ name: 'Groceries' });
    assert.equal(response.status, 400);
    assert.deepEqual(await response.json(), { error: 'Category name already exists in this family' });
    assert.equal(queries.length, 2);
  });
});
