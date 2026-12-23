# `:core:budget` — budgets

## Purpose

The budget logic of the household ledger: what a budget's periods are, the budget model with its dated
limit revisions, the budget lifecycle, and what a budget has spent, how it stands and how much it can
spend per day. Pure Kotlin/JVM, no Android imports, no zone, no third-party runtime dependency (only
`:core:ledger` and, through it, `:core:money`).

**Built so far:** the period maths in `period/` (D1), the model, repositories and `BudgetService` (D2b),
Room (D3), assigning transactions (D3b), and counting, progress, pace and `BudgetProgressService` (D2c).
The screens (D4a to D4h) are in `app`; slice D is complete.

## Responsibilities & boundaries

- **Owns:** `BudgetCalculator`, `DailyPace` and `BudgetProgressService` (what each budget counted and how
  it stands, below); `PeriodType`, `BudgetSchedule`, `BudgetPeriod` and `PeriodCalculator` (where a budget's
  periods start and end, as calendar dates); `Budget`, `BudgetRevision` and what they are made of; the
  budget rules in `BudgetService`; the repository interfaces `BudgetRepository` and
  `BudgetRevisionRepository`; `BudgetAssignmentCheck`, the implementation of the ledger's
  `AssignableBudgets` port (a transaction's `budgetIds` belong to `:core:ledger`).
- **Does not own:** persistence (Room implements the repository interfaces in `app`, from step D3),
  the conversion of a period to epoch milliseconds (a time-zone matter: `:core:ledger` gets
  `TimeWindow.ofDates` in D2a), UI, logging, money (`:core:money`), ids, audit and `LedgerError`
  (`:core:ledger`).
- **Layering:** `money <- ledger <- budget`. `app` depends on this module; this module never depends
  on `app`, and `:core:ledger` never depends on it.
- **Untrusted input:** `BudgetSchedule` is the boundary for the dates a user picks. It refuses a
  missing or stray end date, an end before the start, and any year outside 1 to 9999, with
  `LedgerError.InvalidRange` (a fixed message; no date appears in an error). `BudgetDraft` and
  `BudgetEdit` are the boundary for everything else a user types (see "Budgets" below): a name, a limit,
  a threshold and a scope are checked before anything is written, and a refused call leaves no row and
  no audit entry.
- **No logging, no user text in errors.** Nothing here logs. `LedgerError.DuplicateName("budget")` names
  the kind of record, never the name; no error carries an amount, a name or an id.

## Public interface

### Budgets (package `dev.imagh.pft.budget`)

| API | Behaviour |
|-----|-----------|
| `BudgetService(runner, writer, stores: BudgetStores, scopeCheck, settings, ids)` | The lifecycle and the Home pins, below. Concrete, no interface (one implementation). `BudgetStores(budgets, revisions)` is a plain holder that keeps the constructor at six parameters (detekt) once the service also holds the settings service (D4d). |
| `create(draft): Budget` | Validates, then writes the budget and its revision 1 (effective from the anchor), both audited CREATE and attributed, in one transaction. |
| `edit(id, edit, today): Budget` | Name, threshold, scope (AUTO only) and the limit. A changed limit is written as the revision for the start of the period shown on `today`. A name-only edit writes no revision; an edit that changes nothing writes nothing. |
| `archive` / `unarchive` / `delete` / `restore(id): Budget` | Audited and idempotent. Delete is a tombstone and leaves every revision as it is; restore refuses a name a live budget has taken since. **`archive` and `delete` also drop the budget from the Home pin list in the same transaction** (nothing is written when it was not pinned); `unarchive` and `restore` never re-pin. |
| `setShownOnHome(id, shown)` | Pins the budget to Home (appended to the end of the pin list) or removes just it (D4d, BD17, Q12). The list is the audited setting `home_budget_ids`, written through `SettingsService` (one `app_setting` row per real change: CREATE the first time, UPDATE after); pinning a pinned budget and unpinning one that is not pinned write nothing. A seventh pin is `LedgerError.InvalidRange` (nothing written); pinning an unknown, deleted or archived budget is `NotFound` / `Deleted` / `Archived`; an unpin never looks at the budget, so a stale id can be cleaned up. |
| `BudgetSettingKeys` (`HOME_BUDGET_IDS`, `MAX_HOME_BUDGETS = 6`, `parseHomeIds(stored)`, `formatHomeIds(ids)`) | The pin list's key and its **strict** pure parse and format. The stored text is untrusted: `parseHomeIds` keeps the order, drops blank entries, repeats (the first place is kept) and any entry that is not a plain id (letters, digits, `-`, `_`, at most 40 characters), and keeps at most six good ones; it never throws. `formatHomeIds` applies the same rules, so what is written always parses back, and six ids fit the 256-character setting limit. |
| `get(id, today): BudgetWithLimit?` | The budget and its limit for the period shown on `today`; null if unknown or deleted (an archived one is returned). |
| `lists(): BudgetLists(active, archived)` | Overall budgets first, then by name ignoring case, then by id. Deleted budgets are in neither. |
| `assignable(date): List<Budget>` | The budgets the transaction form offers for a transaction dated `date`: active MANUAL budgets with a period containing `date`, in `lists()` order. A monthly or yearly budget anchored after `date` and a CUSTOM one that ended before it are absent; a NONE budget contains every date on or after its anchor. |
| `Budget(meta, name, schedule, counting, alertThresholdBps)` | The entity. Stored as flat columns (`periodType`, `anchorDate`, `customEndDate`, `countingMode`, `scopeKind`, `categoryIds`, `tagIds`) because the audit check wants a property per column; `schedule`, `counting`, `scope` and `isOverall` read them back. Parts that disagree (a MANUAL budget with a scope, `OVERALL` with ids, `SELECTED` with none, AUTO with no kind) fail closed with `IllegalArgumentException`. |
| `BudgetRevision(meta, budgetId, effectiveFrom, limitAmount)` | The limit from a date on. Its id is `NameBasedId.of("budget-revision", budgetId, effectiveFrom)`, so a second edit in the same period updates it. Never tombstoned. |
| `BudgetCounting` (`Auto(scope)` / `Manual`), `CountingMode`, `BudgetScope`, `ScopeKind` | AUTO counts by scope (empty scope = overall); MANUAL has no scope. The mode is fixed at creation. |
| `BudgetDraft(name, schedule, limit, counting, alertThresholdBps)`, `BudgetEdit(name, limit, scope, alertThresholdBps)` | Untrusted input. An edit has no period fields and no mode; its `scope` is null for a MANUAL budget and non-null for an AUTO one, else `InvalidRange`. |
| `Revisions.limitFor(revisions, periodStart): Paise` | The live revision with the greatest `effectiveFrom` on or before the period start, whatever the list order; none is `IllegalStateException` (stored data is inconsistent). |
| `BudgetRepository`, `BudgetRevisionRepository` | The persistence boundary Room implements in D3 (`allLive()`, `forBudget(id)`). |
| `BudgetAssignmentCheck(budgets)` | The budget side of `:core:ledger`'s `AssignableBudgets` port (D3b, BD16): `requireAssignable(ids)` passes only live, unarchived MANUAL budgets and checks the ids in the order given (`NotFound`, `Deleted`, `Archived`, then `NotAssignable` for an AUTO budget). `TransactionLines` passes only the **added** ids, so a budget archived after it was assigned never blocks an edit. Errors name no budget. |
| `BudgetNames(budgets)` | `name(id): String?`, the name of a budget **whatever its state** (live, archived or deleted), null for an id never stored (D4g). The budget twin of `:core:ledger`'s `RecordNames`, which cannot name budgets; the transaction detail and history use it so a budget deleted after an assignment still reads by name. Reads only; nothing is logged. |
| `scope.BudgetScopeCheck(categories, tags)` | Public class with `internal` operations so the service's public constructor can take it (six parameters). Checks scope references only where they change. |

### Progress (package `dev.imagh.pft.budget`, step D2c)

| API | Behaviour |
|-----|-----------|
| `BudgetProgressService(runner, budgets, revisions, spending, categories)` | The read side. Concrete, no interface. **Each call is one `runner.inTransaction` and at most one `SpendingQueries.spendingBetween`** over the union window of the periods it needs, split into periods and counted in core. Nothing to measure (no budgets, no pins, a NONE budget's history) reads nothing. |
| `overview(today, zone, includeArchived = false): List<BudgetSummary>` | Every **active** budget in its shown period, in `lists()` order (the shared `BUDGET_ORDER`). For the Budgets tab. With `includeArchived` the archived budgets are listed too (deleted ones never), in the same order, each with its own figures and from the same single spending read, so the tab can show its Archived section (D4b). |
| `detail(id, period, today, zone): BudgetDetail` | One budget in one of its own periods: `progress`, the counted `entries` (newest first), `canPrevious` and `canNext` (`next` only once that period has started, so the stepper never passes the current one). An archived budget is shown; unknown or deleted is `NotFound`; a `period` that is not the schedule's own is `InvalidRange`. |
| `history(id, before, count, zone): List<PeriodProgress>` | Up to `count` periods before `before`, newest first, each with **its own limit** (the revision that applied to it, B-4) and no daily pace; empty for CUSTOM and NONE. A negative `count` is `InvalidRange`. |
| `homeCards(pinned, today, zone): List<BudgetSummary>` | The pinned budgets in pin order, whatever their period or mode. An unknown, deleted or archived id is skipped, a repeated id is one card, and a budget that was not pinned is never added. |
| `BudgetCalculator.count(budget, categories, entries): List<BudgetEntry>` | What the budget counts of the entries it is given (already inside the period), newest first then by id. One exhaustive `when` over the counting mode, no `else`. |
| `BudgetCalculator.progress(budget, period, limit, counted, today?): BudgetProgress` | The arithmetic below. A `today` of null means "no daily pace". A limit that is not above zero is `IllegalStateException`. |
| `BudgetCalculator.usedBps(spent, limit)`, `.thresholdAmount(limit, bps)` | The two pieces of arithmetic that can overflow, public so they are property-tested against `BigInteger`. |
| `DailyPace.of(period, remaining, today): Paise?` | See "Daily pace". |
| `BudgetProgress`, `BudgetEntry`, `BudgetStatus`, `BudgetSummary`, `BudgetDetail`, `PeriodProgress` | The result types (plain data). |

**Counting rules (BD8, BD15).** The service passes each budget only the entries whose instant is inside its
period (dates become instants only through `TimeWindow.ofDates`, in the caller's zone, half open).

- **AUTO, overall:** each expense's whole amount, once, uncategorised lines and an EMI included.
- **AUTO, selected:** the sum of the expense's lines whose category is in the scope (a scoped parent also
  covers its sub-categories, archived ones too) **or** that carry a scoped tag. A line counts at most
  once, so a line matching both counts once; a Rs 2,000 expense with a Rs 1,200 Groceries line counts
  Rs 1,200 in a Groceries budget and Rs 2,000 in an overall one.
- **MANUAL:** the whole amount of each expense assigned to the budget, never line shares. It never reads a
  scope (it has none), so a MANUAL budget with no assignments counts **nothing**, never everything.
- Only live expenses are read (income, transfers and tombstones are not), and an entry that counts nothing
  is left out. Σ `counted` = `spent`, in every mode, for the current and past periods.

**Arithmetic (BD7).** Paise and basis points, never a float; every sum is `Paise.plus`, which throws
rather than wraps.

- `spent` = Σ counted, split into `verified` and `unverified` by the transaction's state; `remaining` =
  `limit − spent` (negative when over).
- `thresholdAmount` = `ceil(limit × thresholdBps / 10,000)` (limit Rs 0.99 at 80% is 80 paise, not 79).
- `status`: **OVER** if `spent > limit`, else **AT_THRESHOLD** if `spent >= thresholdAmount`, else
  **UNDER**; so exactly at the limit is AT_THRESHOLD, one paisa more is OVER. Paise are compared, never a
  rounded percentage.
- `usedBps` = `spent × 10,000 / limit`, floored, capped at `BudgetLimits.MAX_USED_BPS` (100,000). The cap is
  taken when `spent / limit >= 10` **before** multiplying, so a huge spend cannot overflow; it is display
  only (a bar), and nothing reads it to decide a status.

**Daily pace.** `floor(remaining / daysLeft)` with `daysLeft = endInclusive − today + 1` over local dates (a
clock change cannot move a day). It is null when nothing remains (`remaining <= 0`), when `today` is not in
the period (a past or future period), and always for NONE (an open period has no days left to spread over).
A small positive remainder floors to zero paise, which is a pace, not null.

**The rules, in one place.**

- A name is trimmed, 1 to 100 characters, and unique among live budgets ignoring case
  (refused through `Validation.requireNameFree`, shared with goals, which compares by `Validation.nameKey`);
  archived budgets hold their name, deleted ones free it, `restore` checks again.
- The limit is positive and at most `LedgerLimits.MAX_AMOUNT`; the threshold is 1 to 10,000 basis points;
  a scope names at most `BudgetLimits.MAX_SCOPE_ITEMS` (50) categories and tags in total.
- An added category must be live, unarchived and an expense category (`NotFound`, `Deleted`, `Archived`,
  `KindMismatch`); an added tag must be live and unarchived. A reference already in the scope may stay
  however its state has since changed, so an edit of the name never fails on an old scope.
- **Limit revisions (B-4).** Create writes revision 1 on the anchor. An edit that changes the limit writes
  the revision for `PeriodCalculator.shown(schedule, today).start`: insert if none, **update** if that
  period already has one (the id is deterministic), so earlier periods keep their limit. For CUSTOM and
  NONE there is one period, so an edit always updates revision 1 and the previous limit stays visible
  in the revision's UPDATE audit entry.

### Periods (package `dev.imagh.pft.budget.period`)

All pure functions over `java.time.LocalDate`.

| API | Behaviour |
|-----|-----------|
| `PeriodType { WEEKLY, MONTHLY, YEARLY, CUSTOM, NONE }`, `repeats` | `repeats` is true for WEEKLY, MONTHLY and YEARLY. CUSTOM and NONE are the **single-period** types: no stepper, no past periods. |
| `BudgetSchedule(type, anchor, customEnd = null)` | The anchor is the date the user picks as "Starts on". `customEnd` is set for CUSTOM and for no other type. Validated in `init`, so `copy()` is checked too. |
| `BudgetPeriod(start, endInclusive)` | `endInclusive == null` is an **open** period (NONE only). `contains(date)` (`in`), `days: Int?` (both ends counted; null for an open period). An end before the start is refused. |
| `PeriodCalculator.containing(schedule, date)` | The period holding `date`: null before the anchor, and after a CUSTOM range. For NONE, the one open period whenever `date` is on or after the anchor. |
| `PeriodCalculator.first(schedule)` | The period that starts on the anchor. |
| `PeriodCalculator.previous(schedule, period)` / `next(schedule, period)` | Null at the first period, and always null for CUSTOM and NONE; `next` is also null once the next period would start after year 9999. |
| `PeriodCalculator.shown(schedule, today)` | The period containing `today`, else the first (today is before the anchor, or a CUSTOM range has ended). |
| `PeriodCalculator.previousPeriods(schedule, period, n)` | Up to `n` earlier periods, newest first; stops at the first; empty for CUSTOM and NONE; a negative `n` is refused. |

### The five period types

- **WEEKLY:** period *k* starts at `anchor + 7k` days (a Monday anchor gives Monday to Sunday).
- **MONTHLY:** period *k* starts in the month `anchor + k months`, on the anchor's day or on the
  month's last day if it is shorter.
  `PeriodCalculator` delegates the month arithmetic to `AnchoredDates` in `:core:ledger`.
- **YEARLY:** the same rule with a 12-month step. A 1 April anchor gives Indian financial years.
- **CUSTOM:** one range, `[anchor, customEnd]`; a date outside it has no period.
- **NONE:** one open period `[anchor, ...)`. A NONE budget may start in the past or the future.

### The 31st rule and the 29 February rule

Every period start is computed **from the anchor, never chained from the previous start**.

- A MONTHLY anchor on the 31st starts on 31 Jan, 28 Feb (29 in a leap year), **31 Mar** (not 28 Mar),
  30 Apr, and so on. Chaining from February's start would stick on the 28th for ever.
- A YEARLY anchor on 29 Feb starts on 28 Feb in a common year and on **29 Feb again** in the next
  leap year: 29 Feb 2028, 28 Feb 2029, 28 Feb 2030, 28 Feb 2031, 29 Feb 2032. A period ends the day
  before the next one starts, so those periods run 29 Feb 2028 - 27 Feb 2029 (364 days) and
  28 Feb 2031 - 28 Feb 2032 (366 days). Every other YEARLY period is 365 or 366 days.

The periods of a repeating schedule are contiguous and never empty: `next(p).start == p.end + 1`
and `previous(next(p)) == p`.

### Behaviours worth knowing

- **Fail closed on a missing limit.** A period with no live revision on or before its start is an
  `IllegalStateException` ("A budget has no limit revision for the period"), in every read. There is no
  zero limit and no fallback to the first revision.
- **Window maths.** `overview` and `homeCards` read once over the union of the shown periods: from the
  earliest start to the latest end, **open-ended as soon as one is a NONE budget** (its period has no end).
  The read is wider than any one period, so each budget filters the result to its own period.
- **The spending read is uncapped.** Nothing on this path takes a page: a test counts more expenses than
  `SearchPage.FETCH_ROWS` through the service.
- **A past period keeps its limit, not its scope.** The limit is the revision that applied then (B-4); the
  scope and the mode are the budget's current ones (they are fixed or edited as a whole).
- **A scoped parent category covers its sub-categories through `CategoryTree.withChildren`** in `:core:ledger`, the one definition (also used by `TransactionFilter.categoryScope`); archived sub-categories count, as their spending is history.

## Data it owns

Two audited entities, written only through `AuditedWriter` (audit types `budget` and `budget_revision`):

| Entity | Audited fields |
|--------|----------------|
| `Budget` | `name`, `period_type`, `anchor_date`, `custom_end_date`, `counting_mode`, `scope_kind` (empty for MANUAL), `category_ids` and `tag_ids` (ids sorted and joined with `,`, empty when none), `alert_threshold_bps` |
| `BudgetRevision` | `budget_id`, `effective_from`, `limit_amount` (paise) |

Their Room tables are in schema v7 (D3). Money is `Paise`, percentages are basis points; there is no
floating point.

## Configuration

Static values are typed constants in `BudgetLimits` (CLAUDE.md §3.5), not environment settings: they
are not secrets and do not vary per install.

| Constant | Value | Meaning |
|----------|-------|---------|
| `MAX_SCOPE_ITEMS` | 50 | Most categories and tags together in one budget's scope |
| `DEFAULT_ALERT_THRESHOLD_BPS` | 8,000 | The alert threshold a new budget starts with (80%) |
| `MIN_ALERT_THRESHOLD_BPS` / `MAX_ALERT_THRESHOLD_BPS` | 1 / 10,000 | The bounds of the per-budget threshold |
| `MAX_USED_BPS` | 100,000 | The display cap of `usedBps` (1,000%) |
| `HISTORY_PERIODS` | 6 | How many past periods the detail's "Past periods" lists |

The **Home pin list** is runtime, per-user data too: the audited setting `home_budget_ids` (an ordered, comma-separated id list, at most six; see `BudgetSettingKeys`), so there is no schema change. The **per-budget alert threshold** itself is runtime, per-budget user data: a column on `budget`,
audited when it changes (CLAUDE.md §3.5), set on create and changed with `edit`. The period rules are
fixed by design, and the year limits (1 to 9999) are the same range `TransactionFilter` uses.

## Dependencies

- `api(project(":core:ledger"))`: ids (`BudgetId`, `BudgetRevisionId`), `AuditedWriter`, `Validation`,
  `LedgerError`, `SettingsService` (the Home pin list), the category and tag repositories the scope check reads. `:core:money` comes with it.
- Tests: `testFixtures(project(":core:ledger"))` (`LedgerTestKit`, the in-memory store and entity
  repository, the audit matchers), plus Kotest (runner, assertions, property) from the
  `pft.kotlin-core` plugin.

## How to run & test

```bash
./gradlew :core:budget:check    # tests, ktlint, detekt and the 90% JaCoCo line-coverage floor
```

Tests are Kotest `FunSpec`s. The budget model and service tests are in `src/test/kotlin/dev/imagh/pft/budget/`
over `BudgetFixture` (a `LedgerTestKit` plus the in-memory `InMemoryBudgetRepository` and
`InMemoryBudgetRevisionRepository` in `.../fakes/`, whose `allLive()` and `forBudget()` return rows
newest first so a service that relied on insertion order is exposed); every refusal test asserts no row
and no audit entry, and a failing-store wrapper proves create and edit are all or nothing. The Home pins
(`BudgetServiceHomePinsTest`, `BudgetSettingKeysTest`) add a `FailingSettings` store that proves archive and
delete are one unit with the pin removal.

The period tests are under `src/test/kotlin/dev/imagh/pft/budget/period/`. The calendar
rules have example tests (the 31st, the leap year, year 9999) and property tests (`checkAll` over
anchors in years 1900 to 2200, including generated 29 Feb and 28th to 31st anchors): every date from
the anchor on is in exactly one period, `next` and `previous` undo each other, and a YEARLY start
keeps the anchor's month and day.

The counting and arithmetic tests are `BudgetCountingTest` (each mode, hand-built entries), its property
test `BudgetCountingPropertyTest` (random scopes, modes and entries against a per-line reference: Σ counted =
spent, verified + unverified = spent, order-independent), `BudgetArithmeticTest` (each status boundary, the
rounding, and `usedBps` and `thresholdAmount` against `BigInteger` with `Paise.MAX_AMOUNT`-sized values) and
`DailyPaceTest`. `BudgetProgressOverviewTest` and `BudgetProgressDetailTest` run the service over
`ProgressFixture`: real `TransactionService` writes (the budget check is the real `BudgetAssignmentCheck`),
the in-memory `SpendingQueries` behind a `RecordingSpending` that records each window, so "one read" is a
count and the union window is asserted exactly.
