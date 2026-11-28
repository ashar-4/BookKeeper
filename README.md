# BookKeeper

BookKeeper is a shared expense tracker for families. Members record spending in Indian rupees (₹), compare monthly totals, set category budgets, and schedule recurring expenses. A family can also import expenses from a Google Sheet, including a sheet that collects Google Form responses.

The React and TypeScript client talks to an Express API backed by PostgreSQL. In development, Vite runs the client and proxies API requests. In production, Express serves both the API and the built client. The same Node.js process runs the recurring-expense and Sheet import worker.

## Run locally

Use Node.js 24 or later with npm, and a running PostgreSQL 15 or later instance. The server scripts use Node's `--env-file-if-exists` flag. The database role needs permission to create and alter tables in the application schema.

1. From the repository root, install the client and server dependencies.

   ```sh
   npm run install:all
   ```

2. Create a local database and copy the environment template. Run the copy step on a fresh checkout.

   ```sh
   createdb expense_tracker
   cp server/.env.example server/.env
   ```

   Set `DATABASE_URL` in `server/.env` to the database you created. The template uses `postgres://localhost:5432/expense_tracker`. If your PostgreSQL installation requires credentials, include the database role and password in the URL. Keep `PGSSL=false` for a local database running without TLS. Set `SESSION_SECRET` to a random value, which you can generate with `openssl rand -hex 32`.

3. Start the app.

   ```sh
   npm run dev
   ```

   Open the local URL printed by Vite, usually `http://localhost:5173`. The API listens on port 4000 and initializes the schema on startup. To check API and database connectivity, run `curl http://localhost:4000/api/health` and look for `{"ok":true}`.

4. Sign up, then create a family or join one with an invite code. Open **Budgets** to create a category, record a purchase under **Add Expense**, and open **Charts** to see it in the totals. **All Expenses** defaults to today. Select **All time** to find a backdated entry.

To run the processes in separate terminals, use `npm run dev:server` and `npm run dev:client` from the root. If you change the API port, update the proxy target as well. See [the environment template](server/.env.example) and [the Vite configuration](client/vite.config.ts).

## Expenses and charts

**All Expenses** supports day, month, year, category, and description or notes filters. Entries have a date, description, positive amount, optional category, and optional notes. Amounts support two decimal places. The list loads in pages, while chart totals cover every matching expense.

**Charts** shows a category breakdown, monthly spending, and the top five categories for the current selection. The comparison card at the top uses the selected category and the current calendar date. Changing the period or text search updates the breakdown below it.

### How the monthly average works

The card divides spending in the tracking window by the number of calendar months in that window. It starts at the family's earliest recorded expense, includes the current month through today, and caps the window at six months. The card displays both the month count and the date range.

For example, if a family starts in July and records ₹50,000 by November 27, the card shows a **5-month average of ₹10,000**. If ₹5,000 of that was groceries, selecting Groceries shows **₹1,000 per month** over the same five months, even if the family only bought groceries in two of them. A month with zero recorded spending counts once tracking has begun. In January the rolling window covers August through January to date. [Chart calculation](client/src/components/SpendingTrends.tsx)

## Budgets, recurring expenses, and members

| Area | How it works |
| --- | --- |
| Budgets | Set a monthly limit per category. The forecast combines posted spending with recurring charges still due for that month. The app flags spending at 80% of the limit and distinguishes a projected overrun from a limit already reached. |
| Categories | Create categories, change their colors, or remove them in **Budgets**. Removing a category keeps its expenses as uncategorized and removes its budget. |
| Recurring | Schedule weekly, monthly, or yearly expenses, then pause or resume the rule. A monthly rule starting January 31 falls on February's last day and returns to March 31. |
| Members | Each family has its own expenses, categories, and budgets. Owners manage roles and invite codes. Codes expire after seven days and can be restricted to an email address. Each family must retain at least one owner. |

The worker runs at startup and checks for due work every minute while the server is running. Each pass handles up to 120 due occurrences per active rule and 200 new source rows per connected Sheet. PostgreSQL records processed occurrences and source rows so a retry can resume after interruption. [Background worker](server/src/worker.js)

## Optional Google Sheets import

1. Enable the Google Sheets API for the service account's project. Set `GOOGLE_SERVICE_ACCOUNT_EMAIL` and `GOOGLE_SERVICE_ACCOUNT_PRIVATE_KEY` on the server, then share the spreadsheet with the service account as a **Viewer**.
2. Authorize the spreadsheet for an existing family. Set `GOOGLE_SHEET_BINDINGS` to a JSON object mapping spreadsheet IDs to numeric family IDs, for example `{"your-spreadsheet-id":1}`, and restart the server. The spreadsheet ID is the part of its URL between `/d/` and `/edit`. An authenticated user's family IDs are available from `GET /api/families`.
3. Put column names in the first row of the source tab. Include **Description** and **Amount** headers and supply a valid **Date** or **Timestamp** for each row. **Category** and **Notes** are optional. Headers are case-insensitive and can appear in any order within columns A–Z.

   | Date | Description | Amount | Category | Notes |
   | --- | --- | ---: | --- | --- |
   | 2026-07-03 | Weekly groceries | 1250.50 | Groceries | Market |

4. As a family owner, open **Sheet Sync**, enter the spreadsheet URL or ID and the tab name, and select **Connect**. The default tab is `Form Responses 1`. Choose **Sync now** to import a batch immediately, or let the worker pick it up.

Append new entries at the bottom of the sheet and preserve the existing row order. The importer identifies each source entry by spreadsheet, tab, and row number. Category names match the family's categories case-insensitively. An unknown category imports as uncategorized, with the original name in the notes. For a rejected row, **Sheet Sync → Import review** shows the reason and lets you correct and retry it. [Import implementation](server/src/googleSheets.js)

## Configuration

The server reads settings from its process environment and, when present, `server/.env`.

| Variable | Purpose |
| --- | --- |
| `DATABASE_URL` | Required PostgreSQL connection URL. The database must exist before startup. |
| `PGSSL` | Set to `false` for local PostgreSQL without TLS. Otherwise the server requests TLS with certificate verification. |
| `PORT` | API listening port. Defaults to `4000`. |
| `NODE_ENV` | Set to `production` to serve the built client and use secure session cookies over HTTPS. |
| `SESSION_SECRET` | Signs login cookies. Required in production. Keep it stable across restarts and instances so existing sessions remain valid. |
| `GOOGLE_SERVICE_ACCOUNT_EMAIL` | Service account email for Sheet imports. |
| `GOOGLE_SERVICE_ACCOUNT_PRIVATE_KEY` | Service account PEM signing key. The importer accepts literal `\n` escapes for line breaks. |
| `GOOGLE_SHEET_BINDINGS` | Spreadsheet-to-family authorizations applied at startup. Defaults to an empty object. |
| `TEST_DATABASE_URL` | Connection URL for a dedicated integration-test database. Set this in the shell running the tests. |

`APP_PASSWORD` is a legacy entry in the environment template and Render blueprint. The active authentication flow uses individual email/password accounts and a signed HTTP-only session cookie. [Authentication implementation](server/src/auth.js)

## API conventions

The browser uses same-origin requests with the session cookie. Account endpoints live under `/api/auth`. Shared data routes start at `/api/families/:familyId` and check the caller's membership. The following paths are relative to that family prefix.

| Path | Purpose |
| --- | --- |
| `/expenses`, `/expenses/:id` | List, create, update, and delete expenses. Listings return `items`, `nextCursor`, `total`, `total_amount`, and available `years`. |
| `/expenses/summary` | Return monthly totals grouped by category for the chart filters. |
| `/categories`, `/budgets`, `/recurring` | Manage categories, monthly limits, and recurring rules. |
| `/members`, `/invites` | List family members, manage roles, and manage invitations. A signed-in invitee accepts a code at `POST /api/invites/accept`. |
| `/sheet-sync`, `/sheet-sync/sync`, `/sheet-sync/imports` | Configure a source, trigger an import, and review source rows. |

For example, `GET /api/families/1/expenses/summary?from=2026-07-01&to=2026-08-01&category_id=2` returns July totals for category 2. Date ranges include `from` and exclude `to`. Expense listings default to 100 rows and accept a `limit` of up to 200. Pass the returned `nextCursor` as `cursor` with the same filters to fetch the next page.

Expense creation accepts an optional `Idempotency-Key` header for safe retries of the same request. Expense and recurring-rule edits use a `version` field. A stale edit returns HTTP 409 so the caller can reload before applying changes. [Client API calls](client/src/api.ts) · [Server routes](server/src/routes)

## Tests and builds

Run these commands from the repository root after installing dependencies.

```sh
npm test --prefix server
npm run build --prefix client
```

The server unit tests exercise recurrence dates and input validation. The client build runs TypeScript checks and creates the Vite bundle in `client/dist`.

The PostgreSQL integration suite runs when `TEST_DATABASE_URL` is set. It creates and removes temporary schemas and tests migrations, family isolation, concurrent updates, imports, budgets, pagination, and server startup. To include it, create a dedicated local test database once, then run the suite with a role that can create schemas in it.

```sh
createdb expense_tracker_test
TEST_DATABASE_URL=postgres://localhost:5432/expense_tracker_test npm test --prefix server
```

## Production deployment

The [Render blueprint](render.yaml) defines a Node web service. Provision PostgreSQL separately, supply `DATABASE_URL` and `SESSION_SECRET` in the service environment, and set the Google variables if using imports. Use HTTPS for the browser-facing service.

The root build installs dependencies, builds the client, and copies its output to `server/public`. On a Node host, run these commands from the repository root after configuring the environment.

```sh
npm run build
NODE_ENV=production npm start
```

Startup applies pending database migrations before listening for requests. The health check at `GET /api/health` queries PostgreSQL. Background imports and recurring generation run inside the web process and catch up in batches when it resumes.

## Where to make changes

| Location | Contents |
| --- | --- |
| [client/src/App.tsx](client/src/App.tsx) | Family selection, navigation, filters, and data loading |
| [client/src/components](client/src/components) | Expense forms, charts, budgets, import review, and member management |
| [client/src/api.ts](client/src/api.ts) and [client/src/types.ts](client/src/types.ts) | Browser API calls and TypeScript data shapes |
| [server/src/index.js](server/src/index.js) | Express app, route registration, startup, and shutdown |
| [server/src/db.js](server/src/db.js) | PostgreSQL pool, schema, and transactional migrations |
| [server/src/routes](server/src/routes) | HTTP handlers for each family resource |
| [server/test](server/test) | Node unit and PostgreSQL integration tests |
