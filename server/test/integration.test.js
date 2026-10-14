import test from 'node:test';
import assert from 'node:assert/strict';
import crypto from 'node:crypto';
import pg from 'pg';
import { spawn } from 'node:child_process';
import { fileURLToPath } from 'node:url';

// Only an explicit test database is used. Production DATABASE_URL is ignored.
test('PostgreSQL integration', { skip: !process.env.TEST_DATABASE_URL }, async t => {
  const schema = `bookkeeper_test_${crypto.randomBytes(6).toString('hex')}`;
  const admin = new pg.Pool({ connectionString: process.env.TEST_DATABASE_URL, ssl: false });
  await admin.query(`CREATE SCHEMA ${schema}`);
  const url = new URL(process.env.TEST_DATABASE_URL);
  url.searchParams.set('options', `-c search_path=${schema}`);
  process.env.DATABASE_URL = url.toString(); process.env.PGSSL = 'false'; process.env.SESSION_SECRET = 'integration-only';
  const { initDb, pool } = await import('../src/db.js');
  const { processDueRecurringExpenses } = await import('../src/recurringProcessor.js');
  const { syncFamilySheet, retryImportRow } = await import('../src/googleSheets.js');
  const { changeMember, acceptInvite } = await import('../src/ownership.js');
  const { getBudgets } = await import('../src/budgetService.js');
  let server;
  try {
    await initDb(); await initDb();
    const q = (sql, params) => pool.query(sql, params);
    await q("INSERT INTO users(id,email,password_hash) VALUES (1,'owner@test','mock'),(2,'other@test','mock'),(3,'third@test','mock')");
    await q("INSERT INTO families(id,user_id,name) VALUES(1,1,'A'),(2,2,'B')");
    await q("INSERT INTO family_members(family_id,user_id,role) VALUES(1,1,'owner'),(1,2,'owner'),(2,2,'owner')");
    await q("INSERT INTO categories(id,family_id,name) VALUES(1,1,'Food'),(2,2,'Private')");
    await t.test('database rejects cross-family categories and recurring references', async () => {
      for(const sql of [
        "INSERT INTO expenses(family_id,description,amount,category_id,date) VALUES(1,'x',10,2,'2026-10-01')",
        "INSERT INTO recurring_expenses(family_id,description,amount,category_id,frequency,start_date) VALUES(1,'x',10,2,'monthly','2026-10-01')",
        'INSERT INTO budgets(family_id,category_id,monthly_limit) VALUES(1,2,100)',
      ]) await assert.rejects(q(sql),err=>err.code==='23503');
      await q("INSERT INTO recurring_expenses(id,family_id,description,amount,frequency,start_date) VALUES(99,2,'private',10,'monthly','2026-10-01')");
      await assert.rejects(q("INSERT INTO expenses(family_id,description,amount,date,recurring_id) VALUES(1,'x',10,'2026-10-01',99)"),err=>err.code==='23503');
    });
    await t.test('recurring transactions survive concurrency, rollback and deletion', async () => {
      await q("INSERT INTO recurring_expenses(id,family_id,description,amount,category_id,frequency,start_date) VALUES(1,1,'Rent',10,1,'monthly','2026-10-01')");
      await q(`CREATE FUNCTION fail_checkpoint() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'injected failure'; END $$;
        CREATE TRIGGER fail_checkpoint BEFORE UPDATE ON recurring_expenses FOR EACH ROW EXECUTE FUNCTION fail_checkpoint()`);
      await assert.rejects(processDueRecurringExpenses({familyId:1,today:'2026-10-01'}));
      assert.equal((await q('SELECT count(*)::integer AS n FROM recurring_occurrences WHERE rule_id=1')).rows[0].n,0);
      await q('DROP TRIGGER fail_checkpoint ON recurring_expenses');
      await Promise.all([processDueRecurringExpenses({familyId:1,today:'2026-10-01'}),processDueRecurringExpenses({familyId:1,today:'2026-10-01'})]);
      assert.equal((await q('SELECT count(*)::integer AS n FROM expenses WHERE recurring_id=1')).rows[0].n,1);
      await q('DELETE FROM expenses WHERE recurring_id=1');
      await q('UPDATE recurring_expenses SET last_generated_date=NULL WHERE id=1');
      await processDueRecurringExpenses({familyId:1,today:'2026-10-01'});
      assert.equal((await q('SELECT count(*)::integer AS n FROM expenses WHERE recurring_id=1')).rows[0].n,0);
    });
    await t.test('imports commit ledger, rows and cursor together; rejected rows can be corrected once', async () => {
      await q("INSERT INTO sheet_bindings VALUES('sheet-a',1)");
      await q("INSERT INTO google_sheet_configs(family_id,sheet_id) VALUES(1,'sheet-a')");
      const options={fetchRows:async()=>[['Description','Amount','Date'],['Imported','12.50','2026-10-14'],['Bad','oops','2026-10-14']]};
      await q(`CREATE FUNCTION fail_sheet_checkpoint() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'injected failure'; END $$;
        CREATE TRIGGER fail_sheet_checkpoint BEFORE UPDATE ON google_sheet_configs FOR EACH ROW EXECUTE FUNCTION fail_sheet_checkpoint()`);
      await assert.rejects(syncFamilySheet(1,options));
      assert.equal((await q('SELECT count(*)::integer AS n FROM sheet_import_rows')).rows[0].n,0);
      await q('DROP TRIGGER fail_sheet_checkpoint ON google_sheet_configs');
      const outcomes=await Promise.all([syncFamilySheet(1,options),syncFamilySheet(1,options)]);
      assert.equal(outcomes.reduce((n,r)=>n+r.imported,0),1); assert.equal(outcomes.reduce((n,r)=>n+r.rejected,0),1);
      const row=(await q("SELECT id FROM sheet_import_rows WHERE status='rejected'")).rows[0];
      const input={description:'Corrected',amount:15,date:'2026-10-14'};
      await assert.rejects(retryImportRow(2,row.id,input),err=>err.status===404);
      const retry=await Promise.allSettled([retryImportRow(1,row.id,input),retryImportRow(1,row.id,input)]);
      assert.equal(retry.filter(r=>r.status==='fulfilled').length,1);
      assert.equal((await q("SELECT count(*)::integer AS n FROM expenses WHERE description='Corrected'")).rows[0].n,1);
      await assert.rejects(syncFamilySheet(1,{fetchRows:async()=>[['Wrong header'],['x']]}),err=>err.status===422);
    });
    await t.test('configuration changes during fetch cannot update the replacement source', async () => {
      let started, release;
      const fetched=new Promise(resolve=>{started=resolve;});
      const values=new Promise(resolve=>{release=resolve;});
      const pending=syncFamilySheet(1,{fetchRows:async()=>{started();return values;}});
      await fetched;
      await q("UPDATE google_sheet_configs SET revision=revision+1,sheet_range='Replacement',last_synced_row=1 WHERE family_id=1");
      release([['Description','Amount','Date'],['stale','20','2026-10-14']]);
      await assert.rejects(pending,err=>err.status===409);
      assert.equal((await q("SELECT count(*)::integer AS n FROM expenses WHERE description='stale'")).rows[0].n,0);
    });
    await t.test('parallel owner demotions preserve one owner and startup does not resurrect removed owners', async () => {
      const outcomes=await Promise.allSettled([changeMember(1,1,1,'member'),changeMember(1,2,2,'member')]);
      assert.equal(outcomes.filter(r=>r.status==='fulfilled').length,1);
      assert.equal((await q("SELECT count(*)::integer AS n FROM family_members WHERE family_id=1 AND role='owner'")).rows[0].n,1);
      // Return actor 1 to owner, remove creator of B, preserve a different owner.
      await q("UPDATE family_members SET role='owner' WHERE family_id=1 AND user_id=1");
      await q("INSERT INTO family_members VALUES(2,3,'owner',now())");
      await changeMember(2,3,2,null); await initDb();
      assert.equal((await q('SELECT count(*)::integer AS n FROM family_members WHERE family_id=2 AND user_id=2')).rows[0].n,0);
    });
    await t.test('invite has one winner and never demotes an existing owner', async () => {
      await q("INSERT INTO family_invites(family_id,code,created_by,expires_at) VALUES(1,'RACE',1,now()+interval '1 day'),(1,'KEEP',1,now()+interval '1 day')");
      const outcomes=await Promise.allSettled([acceptInvite('RACE',2),acceptInvite('RACE',3)]);
      assert.equal(outcomes.filter(r=>r.status==='fulfilled').length,1);
      assert.equal((await acceptInvite('KEEP',1)).role,'owner');
    });
    await t.test('budget forecasts include only ungenerated anchored occurrences', async () => {
      await q('INSERT INTO budgets(family_id,category_id,monthly_limit) VALUES(1,1,20)');
      await q("UPDATE recurring_expenses SET last_generated_date='2026-10-01' WHERE id=1");
      const [current]=await getBudgets(1,{month:'2026-10'}); assert.equal(current.upcoming,0);
      const [next]=await getBudgets(1,{month:'2026-11'}); assert.equal(next.upcoming,10);
      const [later]=await getBudgets(1,{month:'2028-11'}); assert.equal(later.upcoming,10);
    });
    const {createApp}=await import('../src/index.js');
    server=createApp().listen(0,'127.0.0.1'); await new Promise(resolve=>server.once('listening',resolve));
    const base=`http://127.0.0.1:${server.address().port}`;
    const value=`1:${Date.now()+60000}`,signature=crypto.createHmac('sha256','integration-only').update(value).digest('hex');
    const headers={'Content-Type':'application/json',Cookie:`et_session=${value}.${signature}`};
    const request=(path,options={})=>fetch(base+path,{headers,...options,signal:AbortSignal.timeout(3000)});
    await t.test('HTTP family isolation, validation and stale edit errors are bounded JSON', async()=>{
      let res=await request('/api/families/2/expenses'); assert.equal(res.status,403);
      res=await request('/api/families/1/expenses',{method:'POST',body:JSON.stringify({description:'x',amount:1,category_id:2,date:'2026-10-14'})}); assert.equal(res.status,400);
      res=await request('/api/families/invalid/expenses'); assert.equal(res.status,400); assert.ok((await res.json()).error);
      res=await request('/api/families/1/expenses',{method:'POST',body:JSON.stringify({description:'HTTP',amount:3,date:'2026-10-14'})}); assert.equal(res.status,201); const expense=await res.json();
      const input={...expense,amount:4};
      res=await request(`/api/families/1/expenses/${expense.id}`,{method:'PUT',body:JSON.stringify(input)}); assert.equal(res.status,200);
      res=await request(`/api/families/1/expenses/${expense.id}`,{method:'PUT',body:JSON.stringify(input)}); assert.equal(res.status,409);
      res=await request('/api/families/1/expenses',{method:'POST',body:'{"description":'}); assert.equal(res.status,400); assert.ok((await res.json()).error);
    });
    await t.test('paginated reads do not generate expenses or fetch Sheets; totals and summaries span pages',async()=>{
      await q("INSERT INTO expenses(family_id,description,amount,date) SELECT 1,'page',1,'2026-10-14' FROM generate_series(1,5)");
      await q("INSERT INTO recurring_expenses(family_id,description,amount,frequency,start_date) VALUES(1,'Do not generate on GET',7,'monthly','2026-01-01')");
      const first=await (await request('/api/families/1/expenses?limit=2&month=2026-10')).json();
      assert.equal(first.items.length,2); assert.ok(first.nextCursor); assert.ok(first.total>2);
      const second=await (await request(`/api/families/1/expenses?limit=2&month=2026-10&cursor=${first.nextCursor}`)).json();
      assert.ok(second.items.every(item=>!first.items.some(old=>old.id===item.id)));
      assert.equal((await q("SELECT count(*)::integer AS n FROM expenses WHERE description='Do not generate on GET'")).rows[0].n,0);
      const summary=await (await request('/api/families/1/expenses/summary?month=2026-10')).json();
      assert.equal(summary.reduce((sum,row)=>sum+row.amount,0),first.total_amount);
    });
    await t.test('idempotency keys serialize retries and reject changed input',async()=>{
      const path='/api/families/1/expenses';
      const options={ method:'POST',headers:{...headers,'Idempotency-Key':'same-request-123'},body:JSON.stringify({description:'Idempotent',amount:9,date:'2026-10-14'}) };
      const responses=await Promise.all([request(path,options),request(path,options)]);
      assert.deepEqual(responses.map(r=>r.status).sort(),[200,201]);
      const results=await Promise.all(responses.map(r=>r.json())); assert.equal(results[0].id,results[1].id);
      const conflict=await request(path,{...options,body:JSON.stringify({description:'Idempotent',amount:10,date:'2026-10-14'})}); assert.equal(conflict.status,409);
      await q('DELETE FROM expenses WHERE id=$1',[results[0].id]);
      const replay=await request(path,options); assert.equal(replay.status,200);
      assert.equal((await q("SELECT count(*)::integer AS n FROM expenses WHERE description='Idempotent'")).rows[0].n,0);
    });
    await t.test('failed membership queries reach centralized JSON error handling',async()=>{
      const original=pool.query;
      pool.query=()=>Promise.reject(Object.assign(new Error('injected connection failure'),{code:'08006'}));
      try {
        const res=await request('/api/families/1/expenses'); assert.equal(res.status,503); assert.ok((await res.json()).error);
        const auth=await request('/api/auth/status'); assert.equal(auth.status,503);
      } finally { pool.query=original; }
      const malformed=await request('/api/families/1/expenses?cursor=bnVsbA'); assert.equal(malformed.status,400);
    });
    await t.test('unauthorized Sheet connections fail at both HTTP and database boundaries',async()=>{
      await assert.rejects(q("INSERT INTO google_sheet_configs(family_id,sheet_id) VALUES(2,'sheet-a')"),err=>err.code==='23503');
      const res=await request('/api/families/1/sheet-sync',{method:'PUT',body:JSON.stringify({sheet_url:'unknown-sheet'})}); assert.equal(res.status,403);
    });
    await t.test('legacy and interrupted migrations preserve data or roll back safely',async()=>{
      async function fixture(setup, check) {
        const name=`${schema}_legacy_${crypto.randomBytes(3).toString('hex')}`;
        await admin.query(`CREATE SCHEMA ${name}`);
        const db=new pg.Pool({connectionString:process.env.TEST_DATABASE_URL,ssl:false,options:`-c search_path=${name}`});
        try {
          await db.query(`CREATE TABLE users(id SERIAL PRIMARY KEY,email TEXT UNIQUE NOT NULL,password_hash TEXT NOT NULL,created_at TIMESTAMPTZ DEFAULT now());
            CREATE TABLE families(id SERIAL PRIMARY KEY,user_id INTEGER NOT NULL REFERENCES users(id),name TEXT NOT NULL,created_at TIMESTAMPTZ DEFAULT now());
            CREATE TABLE categories(id SERIAL PRIMARY KEY,name TEXT NOT NULL UNIQUE,color TEXT NOT NULL DEFAULT '#123456',family_id INTEGER);
            INSERT INTO users(id,email,password_hash) VALUES(1,'legacy@test','mock');
            INSERT INTO families(id,user_id,name) VALUES(1,1,'Legacy');`);
          await setup(db); await check(db);
        } finally {await db.end();await admin.query(`DROP SCHEMA ${name} CASCADE`);}
      }
      await fixture(async db=>db.query("INSERT INTO categories(id,name) VALUES(1,'Legacy category')"),async db=>{
        await initDb(db); await initDb(db);
        assert.equal((await db.query('SELECT family_id FROM categories WHERE id=1')).rows[0].family_id,1);
        assert.equal((await db.query('SELECT role FROM family_members WHERE user_id=1')).rows[0].role,'owner');
      });
      await fixture(async db=>db.query("INSERT INTO families(id,user_id,name) VALUES(2,1,'Ambiguous'); INSERT INTO categories(id,name) VALUES(1,'Unassigned')"),async db=>{
        await assert.rejects(initDb(db),/ownership is ambiguous/);
        assert.equal((await db.query('SELECT family_id FROM categories WHERE id=1')).rows[0].family_id,null);
        assert.equal((await db.query("SELECT to_regclass('schema_migrations') AS table_name")).rows[0].table_name,null);
      });
      await fixture(async db=>{
        await db.query(`INSERT INTO families(id,user_id,name) VALUES(2,1,'Other'); INSERT INTO categories(id,name,family_id) VALUES(1,'Private',1);
          CREATE TABLE expenses(id SERIAL PRIMARY KEY,family_id INTEGER NOT NULL,description TEXT NOT NULL,amount NUMERIC NOT NULL,category_id INTEGER REFERENCES categories(id),date DATE NOT NULL,notes TEXT,recurring_id INTEGER,created_at TIMESTAMPTZ DEFAULT now());
          INSERT INTO expenses(family_id,description,amount,category_id,date) VALUES(2,'Existing mismatch',10,1,'2026-10-01')`);
      },async db=>{
        await assert.rejects(initDb(db),err=>err.code==='23503');
        assert.equal((await db.query('SELECT category_id FROM expenses')).rows[0].category_id,1);
        assert.equal((await db.query("SELECT to_regclass('schema_migrations') AS table_name")).rows[0].table_name,null);
      });
    });
    await t.test('category deletion clears only optional references and removes its budgets',async()=>{
      await q('DELETE FROM categories WHERE id=1');
      assert.equal((await q('SELECT category_id FROM recurring_expenses WHERE id=1')).rows[0].category_id,null);
      assert.equal((await q('SELECT count(*)::integer AS n FROM budgets WHERE family_id=1')).rows[0].n,0);
    });
    await t.test('CLI startup and graceful shutdown succeed with the migrated schema', async()=>{
      const child=spawn(process.execPath,['src/index.js'],{
        cwd:fileURLToPath(new URL('..',import.meta.url)),
        env:{...process.env,PORT:'0',GOOGLE_SHEET_BINDINGS:'{}',GOOGLE_SERVICE_ACCOUNT_EMAIL:'',GOOGLE_SERVICE_ACCOUNT_PRIVATE_KEY:''},
        stdio:['ignore','pipe','pipe'],
      });
      let output=''; child.stderr.on('data',()=>{});
      const exited=new Promise((resolve,reject)=>{child.once('error',reject);child.once('exit',(code,signal)=>resolve({code,signal}));});
      let timer;
      try {
        await Promise.race([
          new Promise(resolve=>child.stdout.on('data',data=>{output+=data.toString();if(output.includes('API listening'))resolve();})),
          exited.then(result=>{throw new Error(`Server exited before listening: ${JSON.stringify(result)}`);}),
          new Promise((resolve,reject)=>{timer=setTimeout(()=>reject(new Error('Startup timeout')),5000);}),
        ]);
        clearTimeout(timer); child.kill('SIGTERM');
        const result=await Promise.race([exited,new Promise((resolve,reject)=>{timer=setTimeout(()=>reject(new Error('Shutdown timeout')),5000);})]);
        assert.equal(result.code,0);
      } finally {clearTimeout(timer);if(child.exitCode===null)child.kill('SIGKILL');await exited;}
    });
  } finally {
    if(server) await new Promise(resolve=>server.close(resolve));
    await pool.end(); await admin.query(`DROP SCHEMA ${schema} CASCADE`); await admin.end();
  }
});
