# BookKeeper Android parity audit and implementation plan

Audit date: 29 October 2026. Baseline: the existing React client and native Android implementation before the first parity increment.

Android now supports sign-in, family selection, complete expense creation/editing/deletion, category management, a filtered paginated ledger and summary analytics. Full web parity still requires budgets, recurring expenses, Sheet Sync/import review, member management and onboarding. The next increment is Budgets and Recurring, followed by Sheet Sync and rejected-import review.

## Gap analysis

The web has one root URL with conditional authentication/family views and seven local-state tabs, rather than separate URL routes. Source: [App.tsx](../client/src/App.tsx). Android initially used conditional screens without a navigation graph in [AuthScreen.kt](app/src/main/java/com/bookkeeper/android/ui/auth/AuthScreen.kt).

| Web Feature | Android Current State at audit | Action Required |
| --- | --- | --- |
| Sign-in and sign-out | Implemented; session cookie lives in memory | Preserve safe errors; add secure session restoration |
| Sign-up and password confirmation | Missing | Add native registration |
| Family selection and role labels | Implemented | Integrate with family-scoped navigation |
| Family creation, join code, pending invitation acceptance | Missing | Add onboarding and invite flows |
| Add expense with description, amount, date, category and notes | Implemented | Apply shared components and duplicate warning with explicit override |
| Category creation | Name-only creation and reconciliation implemented | Add color choice and management |
| All Expenses totals and cursor pagination | Implemented | Match compact rows, category colors and financial typography |
| Search description/notes, category, All/Day/Month/Year, Clear | Missing | Share typed filters between ledger and analytics |
| Expense edit with version checking and confirmed deletion | Missing | Add edit state, row actions and conflict recovery |
| This month, last month, percentage change, six-month average | Missing | Load complete server summaries |
| Category donut, monthly bars and top five categories | Missing | Render native charts with accessible value lists |
| Category recoloring and deletion | Missing | Add category management, including uncategorization behavior |
| Monthly budgets, progress, alerts, upcoming and projected spending | Missing | Add budget screen using existing forecasts |
| Recurring schedules, next due date, pause/resume and delete | Missing | Add recurring screen and optimistic concurrency |
| Sheet configuration, status, sync now and disconnect | Missing | Add Sheet Sync with owner-only configuration changes |
| Import history and rejected-row correction/retry | Missing | Add import review preserving server processing semantics |
| Member list and current-user role | Missing | Add Members screen |
| Owner invitations, revocation, role changes and removal | Missing | Gate actions by role and handle server authorization failures |
| Persistent light/dark preference | System theme only | Add matching tokens and saved preference |

Invoices, customers, payments, bulk actions, exports, receipts, notifications and offline write synchronization do not currently exist in either client. They are new feature work rather than parity requirements.

## Screen and navigation mapping

| Web view or tab | Android destination | Sequence |
| --- | --- | --- |
| Signin / Signup | Sign-in / registration | Existing sign-in; registration in milestone 3 |
| FamilySelector | Account and families | Existing selection; onboarding in milestone 3 |
| add — Add Expense, also editing | add | Creation and editing implemented |
| charts — Charts | charts | This increment; dashboard equivalent |
| expenses — All Expenses | expenses | This increment; ledger equivalent |
| recurring — Recurring | recurring | Milestone 3 |
| budgets — Budgets and categories | budgets; categories detail currently reached from ledger | Categories implemented; budgets next |
| sheetSync — Sheet Sync and import review | sheetSync | Milestone 3 |
| members — Members and invitations | members | Milestone 3 |

Expose only functional destinations. The first graph includes Charts, All Expenses and Add Expense; subsequent screens join the graph when implemented. It opens the ledger after family selection; the web currently defaults to Add Expense. Product landing behavior should be aligned when the full navigation set is complete.

Supported initial links are `bookkeeper://family/{id}/charts`, `/expenses`, and `/add`. Require sign-in and a loaded authorized family list before navigation; the server checks membership for every family request. Defer links while a submission is unresolved. Each selected family gets a separate back stack; sign-out, expired sessions and lost membership clear private state. Verified HTTPS App Links require the future deployment domain and domain association files.

## Design system alignment

Source of truth: [index.css](../client/src/index.css), [web UI components](../client/src/components/ui), and [chartTheme.ts](../client/src/lib/chartTheme.ts).

| Token | Web light | Web dark | Native adaptation |
| --- | --- | --- | --- |
| Background | #FFFFFF | #08090A | App background |
| Foreground and primary | #0A0A0A | #EDEDEF | Neutral controls and text |
| Primary foreground | #FAFAFA | #08090A | Filled control content |
| Card | #FFFFFF | #0F1011 | Bordered cards, no tonal elevation |
| Popover | #FFFFFF | #141516 | Menus and dialogs |
| Muted | #F4F4F5 | #17181A | Quiet surfaces |
| Muted foreground | #71717A | #8A8F98 | Secondary text |
| Subtle foreground | #A1A1AA | #62666D | Supporting labels |
| Accent | #F4F4F5 | #1B1C1E | Selected navigation surfaces |
| Border | Black 8% | White 7% | Card separators |
| Input border | Black 12% | White 10% | Fields and outline controls |
| Focus ring | Black 35% | White 35% | Focus indication |
| Brand | #5E5CE6 | #7C7BF0 | Charts and brand emphasis |
| Destructive | #DC2626 | #F87171 | Errors and destructive actions |
| Success | #16A34A | #4ADE80 | Positive feedback |
| Warning | #B45309 | #FBBF24 | Forecast and caution states |

Use bundled Geist for interface text and Geist Mono for money, dates and metrics. Match web text sizes where practical: 13sp controls/body, 12sp field labels, 14sp card titles and 18sp metrics. Preserve font scaling and 48dp minimum touch targets. Use 4/6/8/12dp corners, including 6dp controls and 12dp cards, with 4/8/12/16/20/24/32dp spacing. The web uses Lucide outline icons; native navigation initially uses equivalent simple outline glyphs. Pointer hover effects have no mobile counterpart. Expense forms now use shared external-label fields with accessible validation; continue component migration for sign-in and the remaining management screens.

## Data contracts and behavioral rules

Sources: [api.ts](../client/src/api.ts), [types.ts](../client/src/types.ts), [expenses route](../server/src/routes/expenses.js), and [validation](../server/src/validation.js).

| Contract | Native alignment |
| --- | --- |
| `/api/families/{id}/expenses` | Preserve cursor, total count, total_amount and family-wide years; order date DESC, id DESC |
| Filters | URL-encode category_id and trimmed q, maximum 200 characters; use inclusive from and exclusive to for day/month/year |
| `/expenses/summary` | Separate monthly/category projection without expense IDs or family_id; use requested family and generation guards |
| Chart versus comparison filters | Donut, top categories and monthly bars use all active filters; month comparisons use category only, ignoring period/search as on web |
| Expense metadata | Read positive version and category_color; add recurring_id/created_at when those screens need them |
| Category metadata | Preserve color; safely fall back to gray for unsupported color strings |
| Mutations | Keep Idempotency-Key for creates; version required for expense edits and future recurring edits; 409 preserves the draft and requires explicit reload |
| Money and validation | BigDecimal, positive amount <= 10,000,000,000, at most two decimal places; description <= 1000, notes <= 4000; strict calendar date |
| Errors | Safe typed messages; 401 expires session, 403 clears selected family, 404/409 remain distinct, 413 leaves rejected inputs editable; retain successful data during transient refresh failure |
| Transport | One origin-bound in-memory cookie jar; cancellable bounded reads; GET recovery; no automatic mutation replay, including PUT/PATCH and bodyless DELETE |

Totals and rows come from separate backend queries and may briefly differ under concurrent writes; do not require equality. Category ID null means all categories for filtering; the current API cannot select only Uncategorized. Summaries are unpaginated and retain the existing 1 MiB response bound; oversized selections must show an error instead of silently truncating. Comparison requests are bounded to six previous months plus the current month. No raw API bodies or private payloads belong in user-facing errors or logs.

Native BigDecimal calculations preserve the received amounts. The backend currently converts PostgreSQL NUMERIC to JavaScript floating point in [db.js](../server/src/db.js); preserving cents in exceptionally large aggregate totals will require a decimal-string API contract across both clients.

Two central implementation patterns are immutable query snapshots and family/session guards:

```kotlin
val filters = state.filters.toApiFilters() // inclusive start, exclusive end
val session = sessionGeneration
val selection = familyGeneration
val request = ++expensesRequest
val page = repository.getExpenses(family.id, cursor, filters)
if (!isSelection(session, selection) || request != expensesRequest) return
```

```kotlin
coroutineScope {
    val chart = async { repository.getExpenseSummary(familyId, activeFilters) }
    val comparison = async { repository.getExpenseSummary(familyId, categoryOnlyWindow) }
    chart.await() to comparison.await() // never aggregate the first ledger page
}
```

## Milestone 1 exact file plan

Paths below are relative to `android/`.

| File | Responsibility |
| --- | --- |
| app/src/main/java/com/bookkeeper/android/ui/theme/Color.kt | Full palettes and custom semantic roles |
| app/src/main/java/com/bookkeeper/android/ui/theme/Type.kt | Geist and financial typography |
| app/src/main/java/com/bookkeeper/android/ui/theme/Shape.kt | Shared corner sizes and Material shapes |
| app/src/main/java/com/bookkeeper/android/ui/theme/Spacing.kt | Shared spacing and touch-target tokens |
| app/src/main/java/com/bookkeeper/android/ui/theme/Theme.kt | Explicit Material 3 color mapping, saved dark/light choice and system bars |
| app/src/main/java/com/bookkeeper/android/ui/components/BookKeeperComponents.kt | Buttons, fields, bordered cards, badge, category dot, logo, loading, error/retry and empty states |
| app/src/main/res/font/geist_regular.ttf | Geist 400 |
| app/src/main/res/font/geist_medium.ttf | Geist 500 |
| app/src/main/res/font/geist_semibold.ttf | Geist 600 |
| app/src/main/res/font/geist_bold.ttf | Geist 700 |
| app/src/main/res/font/geist_mono_regular.ttf | Geist Mono 400 |
| app/src/main/res/font/geist_mono_medium.ttf | Geist Mono 500 |
| app/src/main/assets/licenses/geist_license.txt | Official font license |
| app/src/main/assets/licenses/geist_ofl.txt | SIL Open Font License |
| app/src/main/assets/licenses/geist_sources.txt | Pinned source commit, download paths and hashes |

Remaining shared component work accompanies the relevant screens: confirmation sheets and refresh feedback. Expense forms have shared external-label fields, accessible validation, confirmation dialogs and destructive actions; sign-in field migration remains open.

## Milestone 2 exact file plan

| File | Responsibility |
| --- | --- |
| app/build.gradle.kts | Compose navigation dependency compatible with existing Kotlin/Compose stack |
| app/src/main/java/com/bookkeeper/android/ui/navigation/BookKeeperDestination.kt | Supported destinations and strict deep-link parser |
| app/src/main/java/com/bookkeeper/android/ui/navigation/BookKeeperNavHost.kt | Family-scoped NavHost, shared header, bottom navigation and guarded back behavior |
| app/src/main/java/com/bookkeeper/android/ui/auth/AuthScreen.kt | Session gate, authorized pending links and family key |
| app/src/main/java/com/bookkeeper/android/MainActivity.kt | Cold and warm intent forwarding |
| app/src/main/AndroidManifest.xml | Supported custom-scheme intent filter |
| app/src/main/res/values/parity_strings.xml | Navigation and filter labels |
| app/src/test/java/com/bookkeeper/android/ui/navigation/BookKeeperDeepLinkTest.kt | Malformed, unsupported and valid link contracts |
| app/src/androidTest/java/com/bookkeeper/android/ui/auth/BookKeeperNavigationTest.kt | Charts/ledger navigation, family isolation, deferred links and Back |

## First screen increment

| File | Responsibility |
| --- | --- |
| data/expenses/ExpenseRepository.kt | Typed filters, monthly summaries, category colors, versions and years |
| data/expenses/OkHttpExpenseRepository.kt | Shared query encoding and strict response parsing |
| ui/expenses/LedgerFilterState.kt | Day/month/year boundaries and labels |
| ui/expenses/ExpenseFilters.kt | Shared period, date, category and search controls |
| ui/expenses/ExpensesViewModel.kt | Debounce, cursor reset, stale-response guards and independent summary loading |
| ui/expenses/ExpensesScreen.kt | Compact financial rows and shared filters |
| ui/dashboard/DashboardModels.kt | Exact aggregate and comparison calculations |
| ui/dashboard/DashboardScreen.kt | Comparison cards, donut, monthly bars, top categories and accessible values |
| res/values/dashboard_strings.xml | Dashboard copy |
| test data and UI directories | Filter, parsing, aggregation, stale-response and navigation regression coverage |

These screen paths are relative to `app/src/main/java/com/bookkeeper/android/` unless prefixed with `res/` or `test`.

## Milestone 3 screen progress

1. Completed: expense editing/deletion, duplicate warnings and category create/color/delete flows. Drafts survive version conflicts; uncertain updates reconcile before retry; successful mutations and refresh failures remain separate.
2. Next: add Budgets with existing upcoming/projected amounts and alerts; add Recurring with weekly/monthly/yearly schedules and versioned pause/resume.
3. Add Sheet Sync, then import history and rejected-row correction. Keep ownership checks, status/error details and explicit retry semantics.
4. Add Members and invitations, then native registration, family creation, join-by-code and pending-invite acceptance. Re-check capabilities after role/membership changes.

Add repositories and ViewModels per feature rather than expanding the expense ViewModel into a controller for the entire app. Every completed feature must cover successful, empty, loading, denied, expired-session and retriable-error states. Align the definition of today across clients: the web currently initializes its day with UTC ISO formatting, while Android uses the device's local calendar date.

## Second increment expense and category management

In All Expenses, each row now offers Edit and Delete. Edit retains the expense ID and sends its loaded version. A conflict keeps the draft and offers Reload latest details; reload replaces it only after a successful explicit read. If a PUT response is lost, retry first reads the current expense and either confirms matching saved fields, retries the original version safely, or reports a conflict. A successful response containing another writer's different fields also preserves the draft rather than reporting success.

Duplicate detection follows the web rule: same date and amount, with category matching when selected, excluding the edited record. It checks records outside the active ledger filters and paginates the selected date. Warnings show at most five examples. A twenty-page scan limit produces an explicit incomplete-check warning; saving still requires acknowledgment. Existing idempotency keys are reused after an uncertain create, without another duplicate preflight.

Delete requires confirmation. Lost responses reconcile through the record read, with 404 confirming absence. Canceling an unresolved deletion closes the dialog, reports that deletion was not confirmed, and refreshes reads without resending the deletion.

Manage categories opens a family-scoped detail screen from All Expenses. It supports creation with a palette or custom hex color, recoloring and confirmed deletion. Deletion makes existing expenses and recurring rules Uncategorized and removes the category's budget. Confirmed changes refresh shared categories and ledger data; deleting the active category clears its stale filter. Category requests preserve immutable inputs for explicit retry, support read-only status checks and can be canceled without claiming success. Family switches and expired sessions clear private category state.

| File | Implementation |
| --- | --- |
| [ExpenseRepository.kt](app/src/main/java/com/bookkeeper/android/data/expenses/ExpenseRepository.kt) | Single-record reads, versioned updates, deletes and category color operations |
| [OkHttpExpenseRepository.kt](app/src/main/java/com/bookkeeper/android/data/expenses/OkHttpExpenseRepository.kt) | Validated payloads, strict identity/version checks, 204 deletes and safe error classification |
| [BookKeeperApiClient.kt](app/src/main/java/com/bookkeeper/android/data/network/BookKeeperApiClient.kt) | One-shot bodies for all mutations, including empty DELETE requests |
| [ExpensesViewModel.kt](app/src/main/java/com/bookkeeper/android/ui/expenses/ExpensesViewModel.kt) | Edit/reload/delete state, bounded duplicate checks and reconciliation |
| [ExpensesScreen.kt](app/src/main/java/com/bookkeeper/android/ui/expenses/ExpensesScreen.kt) | Row actions, edit forms and confirmation dialogs |
| [CategoriesViewModel.kt](app/src/main/java/com/bookkeeper/android/ui/categories/CategoriesViewModel.kt) | Separate family-scoped category state and safe mutation recovery |
| [CategoriesScreen.kt](app/src/main/java/com/bookkeeper/android/ui/categories/CategoriesScreen.kt) | Palette/custom colors, category actions and recovery controls |
| [BookKeeperNavHost.kt](app/src/main/java/com/bookkeeper/android/ui/navigation/BookKeeperNavHost.kt) | Category detail navigation and mutation guards |
| [AuthScreen.kt](app/src/main/java/com/bookkeeper/android/ui/auth/AuthScreen.kt) | Category/session lifecycle, shared refresh and access-failure propagation |
| [MainActivity.kt](app/src/main/java/com/bookkeeper/android/MainActivity.kt) | Category ViewModel creation with the shared authenticated repository |
| [BookKeeperComponents.kt](app/src/main/java/com/bookkeeper/android/ui/components/BookKeeperComponents.kt) | Multiline fields, financial text styling and accessible field errors |
| [expenses.js](../server/src/routes/expenses.js) | New GET /api/families/{familyId}/expenses/{id}, scoped by authorized family with a safe 404 |

The existing web API and mutation endpoints retain their contracts. The added GET endpoint supplies current details for native conflict reload and uncertain-update reconciliation.

## Milestone 4 production polish

Add pull-to-refresh, feedback snackbars, chart exploration and large-text/tablet checks. Add session restoration and process-death recovery for interrupted writes before production use. Offline writes require a durable, family/account-scoped outbox with idempotency and explicit synchronization states; introduce that as production work because neither current client supports it. Verify release HTTPS configuration, signing, privacy/data-deletion flows, crash reporting, accessibility and Play release checks separately from screen parity.

## Completion tracking

The first two increments implement the core theme, three primary navigation destinations, category detail navigation, guarded custom links, live summary charts, server-backed ledger filters and complete expense/category management. Budgets, recurring expenses, Sheet Sync/import review, members, onboarding and milestone 4 production work remain open.

## Validation of the first increment

- 133 unit tests passed, including transport contracts, date boundaries, aggregation, debounce, stale responses, family/session isolation and deep-link parsing.
- Six final focused emulator tests passed on API 37: complete-summary charts, shared filters and Clear, Back from an editable form, Back during an unconfirmed save, sign-in/sign-out, and expense validation/saving.
- Debug APK and instrumentation APK built successfully. Lint reported zero errors and 17 warnings, predominantly dependency/target updates and existing resource/backup configuration.
- Local API health check succeeded. The verified debug APK was installed on the emulator.

The emulator regressions caught and fixed Back-handler ordering: the Add Expense destination must consume Back before NavHost pops its entry, otherwise the still-open draft can reopen the form. Navigation tests now wait for Compose transitions before polling asynchronous state.

## Validation of the second increment

- 193 unit tests passed, including version conflicts, lost-response reconciliation, bounded duplicate checks, category mutation recovery, family/session isolation and mutation transport contracts.
- Ten backend checks passed for family-scoped single-expense reads and category input validation, using stubbed database access.
- Ten selected emulator workflows passed across the initial run and a four-test focused rerun on API 37: edit, conflict reload, duplicate acknowledgment, deletion, category create/color/delete, shared category refresh, category session expiry, both Back behaviors and add-expense validation/saving. The rerun corrected a dialog scrolling interaction and followed recovery of an emulator system ANR that had stolen input focus.
- Debug APK and instrumentation APK built successfully. Lint reported zero errors and the same 17 existing warnings.
- The local API health check succeeded, and the running development server loaded the new single-expense read endpoint.
- The verified debug APK was reinstalled and opened successfully on the emulator after the test run.
