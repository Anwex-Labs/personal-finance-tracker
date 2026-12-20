# `:core:recurring` — recurring transactions and subscriptions

## Purpose

The recurring-rule logic of the household ledger (PRD R-1 to R-5): when a rule falls due, the rule and
occurrence models with rule create, edit, delete and restore, catch-up and the confirm and skip actions,
pause, resume and cancel, and the reads the screens show (what needs the user, what is coming, one rule's detail). Pure Kotlin/JVM, no Android
imports, no zone, no third-party runtime dependency (only `:core:ledger` and, through it, `:core:money`).

**Complete (slice E, steps E1b, E2b to E2d; the Room tables and the screens are in `app`):** the schedule and the occurrence engine in `schedule/`,
`RecurringLimits`, the rule and occurrence models, their repository interfaces, the template check,
`RecurringService` (create, edit, delete, restore, get, pause, resume, cancel), `RecurringCatchUp` (catch-up,
confirm, skip) and `RecurringOverview` (the reads). Room (E3, schema v8) and the screens (E4a to E4f) are in `app` (plan `docs/plans/2026-12-07-m1a-slice-e-recurring.md`).

## Responsibilities & boundaries

- **Owns:** `Frequency`, `RecurrenceSchedule` and `OccurrenceEngine` (the dates a schedule falls due on, as
  calendar dates), `RecurringLimits` (the static bounds), the rule and occurrence models, the rule rules
  (`RecurringService`) and the check of what a rule points at (`RecurringTemplateCheck`), and catch-up, confirm and skip
(`RecurringCatchUp`), which write transactions only through the ledger's `createRecurring` entry points, the status changes
  (`RecurringService`) and the read side (`RecurringOverview`, which never writes).
- **Does not own:** the month arithmetic (`AnchoredDates` is in `:core:ledger`, shared with `:core:budget`),
  persistence (Room implements the repository interfaces in `app`, E3), the conversion of a date to
  epoch milliseconds (a time-zone matter, done by the caller), UI, logging, money (`:core:money`), ids,
  audit and `LedgerError` (`:core:ledger`).
- **Layering:** `money <- ledger <- recurring`. This module does **not** depend on `:core:budget`; `app`
  depends on it and it never depends on `app`.
- **Untrusted input:** `RecurrenceSchedule.validated()` is the boundary for what a user picks (the step,
  the end date, the count, the start). It refuses anything out of range with `LedgerError.InvalidRange`
  (a fixed message; no date or number appears in an error), and the engine runs it on every call, so an
  invalid or corrupt stored schedule never produces a date.
- **Untrusted input, rules:** `RecurringRuleDraft` and `RecurringRuleEdit` are untrusted until the service
  has validated them (name, amount, shape of the accounts and category, schedule, first date), before any
  write. A refused call writes no row and no audit entry. `RecurringRule` and `Occurrence` also fail closed on
  construction with `IllegalArgumentException` (fixed message) when their parts disagree.
- **Never silent (catch-up).** A date the ledger refuses because a reference is deleted or archived becomes a
  PENDING "blocked" occurrence, not a dropped date; any other error is counted in `failedRules`. See
  *Catch-up, confirm and skip* below.
- **No logging, no user text in errors.** Nothing here logs.

## Public interface

Package `dev.imagh.pft.recurring.schedule`.

| API | Behaviour |
|-----|-----------|
| `Frequency` | `DAILY`, `WEEKLY`, `MONTHLY`, `YEARLY`. |
| `RecurrenceSchedule(frequency, every, start, endDate, maxCount, anchorDay = null)` | Plain data (not checked on construction, so a stored row can be rebuilt through it). `every` is the step in `Frequency` units; `start` is due date 0; at most one of `endDate` (the last day a date may fall on, inclusive) and `maxCount` (how many dates there are in all) is set. `anchorDay` is the real day of the month when `start` was clamped to a short month's last day (28 Feb standing for the 31st); null means the start's own day. |
| `RecurrenceSchedule.validated(): RecurrenceSchedule` | Returns the schedule or throws `LedgerError.InvalidRange` when: `every` is outside `1..99`; both `endDate` and `maxCount` are set; `endDate` is before `start`; `maxCount` is outside `1..1,200`; `start` or `endDate` is outside years 1 to 9999; `anchorDay` is set but not canonical (frequency MONTHLY or YEARLY, `start` the last day of its month, `start.day < anchorDay <= 31`). |
| `OccurrenceEngine.dueDates(schedule, from, through): List<LocalDate>` | The due dates in `[from, through]`, both inclusive, ascending. Empty when `from > through` or the range is before the start or after the end. Splitting a range at any day loses no date and repeats none (`dueDates(a, b) + dueDates(b + 1, c) == dueDates(a, c)`), which is what catch-up relies on. The list is as long as the range, so callers ask for a bounded one. |
| `OccurrenceEngine.isDueDate(schedule, date): Boolean` | Whether `date` is one of the schedule's due dates. |
| `OccurrenceEngine.firstOnOrAfter(schedule, date): LocalDate?` | The first due date on or after `date` (the start if `date` is earlier), or null once the schedule has ended. |

**The rule (plan ED2).** Due date *k* (0 is the start) is computed **from the start, never chained from the
previous date**, so a rule on the 31st comes back to the 31st after February:

- DAILY: `start + k·every` days. WEEKLY: `start + 7·k·every` days.
- MONTHLY: `AnchoredDates.monthsFrom(start, k·every, day)`: `day` is `anchorDay`, or the start's day when
  there is none; a shorter month gives its last day (31 Jan, 28 Feb, 31 Mar, 30 Apr...). Start 28 Feb with
  anchor 31 gives 28 Feb, 31 Mar, 30 Apr.
- YEARLY: `AnchoredDates.monthsFrom(start, 12·k·every, day)`: a 29 Feb start is 28 Feb in a common year and
  29 Feb again in the next leap year; a 28 Feb start anchored on 29 does the same.
- `anchorDay` (AN2) has one canonical form, MONTHLY or YEARLY only, with `start` the last day of its month
  and `start.day < anchorDay <= 31`, so the start is always due date 0 and an anchor never repeats the
  start's day.
- A date exists only while `k < maxCount` (when set), it is on or before `endDate` (when set), and its year
  is 9999 or less.

The first date of a range is found by an estimate (`ceil` of the days over the step, or the month count
floor-divided by the step in months, plus one if that date is still before the range), never by walking from
the start, and the engine stops at the range end, so a range near year 9999 is short, not an error. Day and
month counts are `Long`, and a range is clamped to years 1 to 9999 before any date is built, so no input
overflows `LocalDate`.

Package `dev.imagh.pft.recurring`.

| API | Behaviour |
|-----|-----------|
| `RecurringRule` | The rule: name, `kind`, `type`, `amount`, accounts, `categoryId`, `tagIds`, the schedule as flat fields (`frequency`, `repeatEvery`, `startDate`, `endDate`, `maxCount`, `anchorDay`; `schedule` offers them as a `RecurrenceSchedule`), `mode`, `status`, `statusSince`. `init` fails closed: a transfer has a destination and no category, other types have no destination, a subscription is an expense, `statusSince` is null exactly when ACTIVE, and the schedule passes `schedule.validated()` (so a bad one, including an inconsistent `anchorDay`, is `LedgerError.InvalidRange`, not `IllegalArgumentException`). `anchorDay` (F5d) is create-only, audited as `anchor_day`, and set only by `EmiRuleWriter`: the loan's real day (29 to 31) when the start was clamped to a short month's last day, else null. Amount positivity is the service's check (and the Room mapper's in E3). |
| `RuleKind`, `RuleMode`, `RuleStatus` | `RECURRING` / `SUBSCRIPTION` / `EMI` (F2: a loan's instalment, always an expense, managed from its loan); `AUTO` / `CONFIRM`; `ACTIVE` / `PAUSED` / `CANCELLED`. |
| `RecurringRuleDraft`, `RecurringRuleEdit` | What the user enters for a new rule, and for an edit (name, amount, accounts, category, tags, end or count, mode). Untrusted until validated. |
| `Occurrence`, `OccurrenceState` | What became of one due date: `PENDING`, `CREATED` or `SKIPPED`. `transactionId` is set exactly when CREATED. At most one per `(rule, due date)`. |
| `RecurringRuleRepository`, `OccurrenceRepository` | The store interfaces Room implements in `app` (E3). |
| `RecurringStores(rules, occurrences)` | Holds both stores, so a service constructor stays within detekt's limit. |
| `RecurringTemplateCheck(accounts, categories, tags)` | Public class with `internal` operations (so `RecurringService`'s public constructor can take it): `requireNew` refuses a new reference that is missing, deleted or archived (a category also of the wrong kind); `problems` reads which references of a rule are unusable now. |
| `TemplateProblem(record, recordId, state)` | One unusable reference: `TemplateRecord` (`ACCOUNT`, `DESTINATION`, `CATEGORY`, `TAG`), the id (never a name), and `ProblemState` (`MISSING`, `DELETED`, `ARCHIVED`; DELETED wins over ARCHIVED). |
| `RecurringService(runner, writer, stores, templateCheck, ids)` | `create(draft, today)`, `edit(id, edit)`, `delete(id)`, `restore(id)`, `get(id)`, `pause(id, today)`, `resume(id, today)`, `cancel(id, today)`. **EMI rules (F2, FD9):** `RecurringRule.loanId` is set exactly when the kind is `EMI` (fixed at creation, audited `loan_id`), and its `init` also requires an EMI to be an expense. `RecurringRuleDraft.validated()` refuses an `EMI` draft first, with `LedgerError.ManagedByLoan`, and `create`, `edit`, `delete` and `restore` refuse an EMI rule (deleted or not) with the same error, before anything is written (no row, no audit entry); `pause`, `resume` and `cancel` still work on it. Only the loan's own writer (a later slice F PR) creates or changes an EMI rule. |
| `RecurringOverview(...)` | The reads (below): `lists(today)`, `upcoming(today, days)`, `home(today)`, `detail(id, today)`. |
| `DueItem(rule, dueDate, overdue, blocked)` | One date the user may act on. |
| `RuleSummary(rule, nextDue)` | One row of the active or inactive list. |
| `RecurringLists(needsYou, active, inactive)` | The rules screen. |
| `HomeUpcoming(needsYou, upcoming, total)` | The Home reminder; `total` counts every waiting and upcoming date, shown or not. |
| `RuleDetail(rule, nextDue, recent, problems)` | One rule's detail; `recent` is the newest 24 occurrences, newest first; `problems` are the ED11 unusable references. |
| `RuleDates` | `internal` (`next`, `between`): the one place "which dates is this rule due on" is answered for a rule. It delegates to `OccurrenceEngine`; catch-up and the reads both use it. |

**Rule rules (plan ED11, ED12).**

- Names are required, trimmed, at most 100 characters, and **not unique**. The amount is positive and within
  the ledger's maximum.
- The first date of a **new** rule may be at most `MAX_PAST_START_DAYS` (366) days before today; an edit
  never re-checks it. Kind, type, frequency, "every" and start date are fixed after creation (plan §12 Q1);
  an edit changes only the rest, and one that changes nothing writes nothing.
- A subscription that is not an expense is `KindMismatch`. A transfer with no destination is
  `NotFound("account")`, with the same account `SameAccount`, with a category `TransferCannotBeItemised`; a
  destination on a non-transfer is `InvalidRange`. There is no per-rule tag limit.
- **References are checked where they change (ED11).** A new account, destination, category or tag must be
  live and unarchived; one the rule already had may be stale, so an edit never makes the user fix a field
  they did not touch. A kept category is still read for its kind.
- Edit is allowed on a paused or cancelled rule. Delete is a tombstone and restore undoes it (both audited
  and idempotent); restore does not check the references, and a rule's occurrences are never touched.

**Catch-up, confirm and skip (plan E2c).**

| API | Behaviour |
|-----|-----------|
| `RecurringCatchUp(runner, writer, stores, transactions, transfers, links)` | `catchUp(today, zone): CatchUpResult`, `confirm(ruleId, dueDate, adjust, today, zone): Occurrence`, `skip(ruleId, dueDate, today): Occurrence`. **EMI rules (F5b, FD12):** for a rule with a `loanId`, `links.linkEmi` runs right after the transaction is written, **in the same date's transaction** (audit: the transaction's CREATE, its line's CREATE, then an UPDATE of `loan_id`, all with one source: `RECURRING` for catch-up, `MANUAL` for a confirm). A link the ledger refuses (the loan was deleted or is gone) rolls the whole date back, so there is never a half-linked EMI: an AUTO date waits as PENDING through the blocked path (counted in `blocked`), and a confirm is refused with `Deleted("loan")` and writes nothing. That state is unreachable through `LoanScheduleService` (deleting a loan deletes its rule); it only follows a loan deleted directly through `LoanService`. Other rules never reach the link. |
| `CatchUpResult` | Counts only (no amounts, payees, ids or text): `created`, `pending`, `blocked`, `failedRules`. |
| `ConfirmAdjust(amount: Paise?, occurredOn: LocalDate?)` | The optional adjusted amount and date for a confirm; untrusted, still validated. |
| `RecurringIds` | `internal`: the deterministic ids (occurrence, transaction, transfer group, plan ED6); only core uses it and tests pin them. |

- **Catch-up** writes every due date from a rule's start through its last day (today while ACTIVE; the day it
  was paused or cancelled otherwise), **minus** dates that already have an occurrence row, each in its own
  transaction. AUTO rules give an UNVERIFIED `RECURRING` transaction and a CREATED occurrence (audit
  RECURRING); CONFIRM (ask-first) rules give a PENDING occurrence and no transaction. It is idempotent (a
  second run writes nothing), never writes a future date, and never recreates a transaction the user
  deleted (its CREATED occurrence guards the date).
- **Never silent.** An AUTO date the ledger refuses because a referenced account, category or tag is deleted
  or archived becomes a PENDING "blocked" occurrence, counted in `blocked` (waiting for the user). Any other
  unexpected error for a rule is counted in `failedRules`; the other rules still run, nothing is written for
  the failed date and the next run retries it. `CancellationException` is never swallowed. Nothing is
  logged in core.
- **`pending` and `blocked`.** `pending` counts CONFIRM dates only; blocked AUTO dates are in `blocked`.
  Both are PENDING rows, so the UI's "waiting" figure is `pending + blocked`.
- **Confirm** (user) writes a VERIFIED transaction with the deterministic id (audit MANUAL) and sets the
  occurrence to CREATED, with an optional adjusted amount and date. Confirming again is a no-op (a malformed
  adjustment is still refused). **Skip** sets SKIPPED. Both act on a waiting date or the rule's next
  upcoming date (the first due date after today with no row, ACTIVE rules only, so paying early works),
  refuse a non-due or out-of-range date with `InvalidRange`, and refuse a deleted rule.
- A transfer occurrence's `transactionId` is the OUT leg's id.

**Pause, resume and cancel (plan E2d).**

- **pause** makes an ACTIVE rule PAUSED since today; pausing a PAUSED rule is a no-op that keeps the first date;
  a CANCELLED rule is `InvalidRange`. **cancel** makes ACTIVE or PAUSED CANCELLED since today (a PAUSED rule keeps
  its pause date); cancelling a CANCELLED rule is a no-op.
- **resume** makes a PAUSED or CANCELLED rule ACTIVE and, in the same transaction, writes one SKIPPED occurrence
  (audited MANUAL, one entry each) for every due date strictly after the day it stopped and strictly before
  today that has no row. Today's date and the stop day itself are left to catch-up; nothing past the end date
  or count is written. Resuming an ACTIVE rule is a no-op. If any insert fails, the rule is still PAUSED and no
  row or audit entry exists, so a retry works. A cancelled long-ago daily rule writes one SKIPPED per day in one
  transaction, bounded by the schedule's end.
- All three refuse a deleted or unknown rule with `NotFound` / `Deleted`. A restored rule's gap is filled by the
  next catch-up, not by restore.

**The reads (plan ED13).** Each runs in one transaction, never writes, and leaves deleted rules off every list.

| API | Behaviour |
|-----|-----------|
| `lists(today)` | `needsYou`: waiting dates of live rules of any status, oldest first, then name key, then id (`overdue` is before today; `blocked` is an AUTO date the ledger refused). `active`: ACTIVE rules by next due date, a rule with none last. `inactive`: PAUSED and CANCELLED rules by name. |
| `upcoming(today, days)` | ACTIVE rules' dates in `[today, today + days]`, both inclusive (day 7 in, day 8 out), as `DueItem`s with `overdue` and `blocked` false; a rule due twice in the window appears twice. `days` outside `0..MAX_LOOKAHEAD_DAYS` is `InvalidRange`. |
| `home(today)` | At most `HOME_ROWS` (3) rows, waiting dates first, then upcoming ones (the 7-day look-ahead) in the room left; `total` counts all for "See all". |
| `detail(id, today)` | `RuleDetail?`: null for an unknown or deleted rule. |

A rule's *next due* date is the first date from today on with no occurrence row, so a date confirmed or
skipped early is passed over. The reads load every live rule and then its occurrences (N+1), which is fine at
household scale; E3 kept them as they are.

**A loan's EMI schedule (slice F, F5a; package `recurring/loan`, plan FD9 to FD11).** `RecurringService` refuses to
create, edit, delete or restore a rule of kind `EMI` (`ManagedByLoan`), so a loan's schedule has its own writers.

| API | Behaviour |
|-----|-----------|
| `EmiSchedule(accountId, mode)` | What the user chooses for a schedule: the account the EMIs are paid from and the mode (AUTO or CONFIRM). Everything else comes from the loan. |
| `EmiRuleWriter(writer, stores, templateCheck, categories, ids)` | `create(loan, schedule, today, linkedEmis = 0)`, `sync(rule, loan, schedule)`, `delete(rule)`, `restore(rule)` and `ofLoan(loanId)` (every rule of the loan, deleted ones included, sorted by id). Each write is one `AuditedWriter` call; the checks before it only read, so a refusal writes nothing. **The app does not call it**: `LoanScheduleService` does, inside the loan's transaction. |
| `LoanScheduleService(runner, loans, links, recurring, emiRules)` | The app's one entry for a loan and its schedule: `create`, `edit`, `addSchedule`, `close`, `reopen`, `delete`, `restore` and `scheduleOf`. **Each is one `runner.inTransaction`**, so the loan, its rule and a converted purchase are written together or not at all. No `ui/` code calls `LoanService` for these (its `close` or `delete` would leave the schedule running). |
| `RecurringRuleRepository.rulesOfLoan(loanId)` | Every rule whose `loan_id` is the loan, **deleted ones included**, in no particular order; a loan has at most one live EMI rule. Room serves it from the existing `loan_id` index (no schema change). |

**The rule built for an EMI.** Its name is the loan's display name; it is an EXPENSE of the loan's EMI amount from
`EmiSchedule.accountId` in the system "Loan EMI" category, no tags, MONTHLY, every 1, ACTIVE, in the chosen mode.
The **start** is `AnchoredDates.monthsFrom(firstEmiDate, paid)`, the first EMI not yet paid, so a 2019 loan with 80
EMIs paid starts this year; `paid` is `emisBeforeTracking` plus the loan's live linked EMIs (none for a new loan, so
`create` is unchanged for it). `maxCount` is `tenureMonths - paid`, or none for a loan with no tenure; nothing left
(`paid` at or past the tenure) is `InvalidRange`. The usual 366-day start limit applies to that start (a start older
than that is refused with `InvalidRange`, and the user is asked how many EMIs were already paid), and a loan has **one
live rule**: a second `create` is refused. The start, anchor and count come from one public function,
**`emiRecurrence(firstEmiDate, tenureMonths, paid): RecurrenceSchedule`** (`loan/EmiSchedule.kt`, F6c), validated, which
`EmiRuleWriter.create` writes and a form can preview with `OccurrenceEngine.dueDates` (it throws `InvalidRange` when
nothing is left).

- **`sync`** is one audited UPDATE of whichever of `name`, `amount`, `max_count`, `account_id` and `mode` changed;
  nothing changed writes nothing (no audit entry). The account is checked live and unarchived only when it changes, so
  a rule whose account was archived since can still be re-synced. Start date, anchor day, category, status and the EMIs already
  created are never touched. The count is read off the rule's own start (the tenure less the months from the first
  EMI's month to the rule's start, which is `emisBeforeTracking` plus the EMIs linked when it was added), so a tenure
  edit keeps the schedule after those EMIs; a tenure at or below them is `InvalidRange` (the rule would have none left). `LoanScheduleService.edit` re-syncs name, amount and count (the count follows a changed tenure) even when no
  `EmiSchedule` is passed, and then the rule keeps its own account and mode; a loan with no rule is only edited (`edit`
  never creates one, `addSchedule` does).
- **Close** cancels the rule since the closing day and **reopen** resumes it, recording the dates inside the closure as
  SKIPPED so they stay visible (plan §12 Q8); both use `RecurringService`'s own status functions.
- **Delete** tombstones the loan and its live rule; **restore** brings back the loan and every deleted EMI rule of
  that loan (exact, because nothing else deletes one). Both go through `EmiRuleWriter` only.
- **`addSchedule`** is refused on a closed loan (reopen it first). **It starts after the EMIs the loan already has**
  (F6c, owner decision 2026-12-18): `paid` is `emisBeforeTracking` plus `LoanLinks.emiCount` (the live EMIs linked by
  `loan_id`; a purchase converted into the loan is not one), so a 12-month loan from 5 Jan 2026 with three manual EMIs
  gets a rule from 5 Apr with 9 EMIs, and catch-up never repeats Jan to Mar. EMIs are **counted, not dated**: one paid
  early or late must not make the next date duplicate. The 366-day limit applies to the new start, and `paid` at or
  past the tenure is `InvalidRange` (the detail does not offer the action). With no linked EMIs the rule is what it
  was. `InvalidRange` still has three meanings here (start too old, a live rule exists, a closed loan) and now a
  fourth, all EMIs paid. A loan whose EMIs are all paid is not closed by itself; the detail offers "Close loan".

**The anchor day (F5c, F5d; plan AN1 to AN9).** A loan whose first EMI is on the 29th to 31st keeps that day. When
the start (`AnchoredDates.monthsFrom(firstEmiDate, paid)`) lands in a shorter month it is clamped to that
month's last day, and `EmiRuleWriter.create` then sets `RecurringRule.anchorDay` to the first EMI's day, only when
that day is greater than the start's (the schedule refuses an anchor equal to its start's day, so there is one form for
one schedule). That rule is the public function **`emiAnchorDay(firstEmiDate, start): Int?`**
(`loan/EmiSchedule.kt`, F6b): the one rule behind `emiRecurrence`, so `EmiRuleWriter.create` and the app's loan form preview
show the same dates. A first EMI on 31 Oct 2025 with 4 EMIs paid starts on
28 Feb 2026 with anchor 31, so its dates are 28 Feb, 31 Mar, 30 Apr and so on, the loan's own
(`LoanProgress.lastEmiDate` agrees). Any other start has no anchor. `sync` never touches it. The anchor is set at
creation only, and no rule that existed before v10 has one: its dates are unchanged and nothing is back-dated or
skipped.

## Data it owns

The rules and their occurrences (the Room tables are `recurring_rule`, `recurring_rule_tag` and `recurring_occurrence`, schema v8, in `app`; v9 adds `recurring_rule.loan_id`, v10 adds `recurring_rule.anchor_day`). Every write goes through
`AuditedWriter`, so each create, edit, delete and restore is audited under the types `recurring_rule` and
`recurring_occurrence`. A CREATE entry omits null fields; `tag_ids` is the ids sorted by text and joined with
`,` (null when there are none), so the same set always audits the same way. Enums are audited by name, dates
as ISO text and the amount in paise.

The in-memory fakes (`InMemoryRecurringRuleRepository`, `InMemoryOccurrenceRepository`) are under
`src/test/.../fakes/` and stay in this module's tests until slice F moves them to `testFixtures`.
`InMemoryOccurrenceRepository` mirrors the table's UNIQUE `(rule, due date)`: it throws
`IllegalStateException` on a duplicate, on update too (exempting the row's own id).

## Configuration

Static values are typed constants in `RecurringLimits` (CLAUDE.md §3.5), not environment settings: they are
not secrets and do not vary per install. Per-rule choices (mode, status, schedule) are database data,
audited when they change (pause, resume, cancel and edit are each an audit entry).

| Constant | Value | Meaning |
|----------|-------|---------|
| `MAX_EVERY` | 99 | Largest "every N" of a schedule |
| `MAX_COUNT` | 1,200 | Most dates a schedule may be limited to |
| `MAX_PAST_START_DAYS` | 366 | How far back a new rule's first date may be (used from E2b) |
| `LOOKAHEAD_DAYS` | 7 | How many days ahead the Home reminder looks (`home`) |
| `MAX_LOOKAHEAD_DAYS` | 366 | Widest window `upcoming` answers, so a daily rule cannot build billions of dates |
| `HOME_ROWS` | 3 | Rows on Home (`home`) |
| `DETAIL_DATES` | 24 | Occurrences a rule's detail lists as `recent` (`detail`) |

The year limits (1 to 9999) are the range `BudgetSchedule` and `TransactionFilter` use.

## Dependencies

- `api(project(":core:ledger"))`: `AnchoredDates`, `LedgerError`, and (from E2) ids, `AuditedWriter` and
  the repositories the services read. `:core:money` comes with it. Not `:core:budget`.
- Tests: `testFixtures(project(":core:ledger"))` (`LedgerTestKit`, the in-memory store, the audit matchers),
  plus Kotest (runner, assertions, property) from the `pft.kotlin-core` plugin.

## How to run & test

```bash
./gradlew :core:recurring:check    # tests, ktlint, detekt and the 90% JaCoCo line-coverage floor
```

Tests are Kotest `FunSpec`s under `src/test/kotlin/dev/imagh/pft/recurring/`. To run only this module's tests through
the agent runner, use `runner.py start <worktree> <tag> :core:recurring:test`. The EMI schedule (F5a) has tests under
`loan/` (the rule's dates, count and limits, `sync`, and `LoanScheduleService`'s lifecycle); its atomicity is proved
with `fakes/FailingRuleWrites`, a rule store that fails on every insert and update once `armed` is set. A refusal
test shows the service's transaction only when the refusal comes after a write (`create`, `edit`); for `close`,
`reopen`, `delete` and `restore` nothing can be refused after the loan is written, so those need a store that fails. `app` repeats the proof at real Room (`RoomLoanScheduleIntegrationTest`). The EMI linking (F5b) is `loan/RecurringCatchUpEmiTest` (real ledger, rolled-back dates, the audit sources) and, at real Room, the loan detail, an AUTO budget on Loan EMI and a gated race test (two concurrent catch-ups leave one linked EMI per date), `RoomRecurringEmiIntegrationTest`. Closed-loan tests pin that a cancelled rule's owed dates and a confirm after closing still link. E2d has `RuleDatesTest` (pure),
`RecurringStatusTest` (pause, resume, cancel, including resume's atomicity with a store that fails on the Nth
skipped insert) and `RecurringOverviewTest` (the reads; one test compares rules, occurrences and audit before
and after all four to show a read never writes). Catch-up (E2c) has
`RecurringCatchUpTest` and `RecurringConfirmTest` against the real ledger and in-memory store, with the
failure doubles in `fakes/OccurrenceRepositoryDoubles.kt`. The rule side (E2b) has
`RecurringRuleTest` and `OccurrenceTest` (construction and audit fields), `RecurringRuleDraftTest` and
`RecurringRuleEditTest` (the pure checks), `RecurringTemplateCheckTest`, and `RecurringServiceCreateTest`,
`RecurringServiceEditTest` and `RecurringServiceLifecycleTest` against the real `AuditedWriter` and the
in-memory ledger store (outcomes and audit entries, never mock calls). The schedule side: `RecurrenceScheduleTest`
checks each `validated()` rule at both edges of its bound. `OccurrenceEngineTest` has the example sequences
(daily, weekly from a Wednesday, monthly from 31 Jan, monthly every 2, yearly from 29 Feb 2028), the end
date, the count, ranges, year 9999 and agreement between `isDueDate`, `firstOnOrAfter` and `dueDates`.
`OccurrenceEnginePropertiesTest` runs `checkAll` over generated schedules (starts in years 1900 to 2200
including month ends and 29 Feb, every 1 to 99, an end date, a count or neither): dates strictly increase,
are in range and each is due; the dates equal the JDK's `start.plusMonths(k·every)` and the like (an
independent oracle that is never chained); a range split at any day loses and doubles nothing; and a range
equals the run from the start, filtered.
