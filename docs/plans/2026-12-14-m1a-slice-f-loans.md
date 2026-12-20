# Plan: M1a slice F — Loans and EMIs (reviewed and consolidated)

| Field       | Value |
|-------------|-------|
| Date        | 2026-12-14 |
| Author      | architect |
| Status      | Approved 2026-12-14 (owner accepted every §12 default: Q1..Q11 all Yes); F0 done |
| Related ACs | PRD LN-1, LN-2 (manual parts), LN-3 (paid derived from linked EMIs), LN-4 (schedule feeds the recurring engine; matching an SMS is M1b), LN-5; L-5 (EMIs are expenses, not transfers), L-6/X-1 (generated EMIs unverified, source `recurring`), L-8/INT-2 (attributed, audited), INT-3 (tombstones), INT-6 (derived totals only); CLAUDE.md §3.8 (nothing silently dropped, merged or altered) |
| Plan owner  | akashg (repo owner) |

**Foundation.** Slice E is merged to `main` (PR #141, `91d137c`), so the schema is at v8 (`app/src/main/kotlin/dev/imagh/pft/app/data/PftDatabase.kt:92`) and slice F's change is **v8 → v9**. Cut `feat/m1a-loans` from that `main`. Every `file:line` below was taken at `91d137c`.

**Why this plan exists.** Slice F was specified only in outline, before slices C, D and E were built:
- the M1a plan, steps F1..F3, §3.2 item 7, §4 row v9 and the PR row ([`2026-10-28-m1a-core-ledger.md`](2026-10-28-m1a-core-ledger.md) `:402-412`, `:57`, `:176`, `:474`);
- the slice E plan's forward notes: `RuleKind.EMI` and `recurring_rule.loan_id` arrive in F ([`2026-12-07-m1a-slice-e-recurring.md`](2026-12-07-m1a-slice-e-recurring.md) §2.2 item 1, §4 "Forward deltas");
- the slice D forward note: F2 adds "not neutralised" to `spendingBetween` (M1a `:410`);
- the itemised amendment: an EMI is one `LOAN_EMI` line; a converted itemised purchase leaves spending whole (M1a `:408`);
- the slice C plan's "Loan chip | — | slice F" (`2026-11-18-m1a-slice-c-transactions.md:45`);
- the design-system row "F3 uses `ProgressMeter`" (M1a `:154`).

This plan reviews them against the code and is the **one** document an agent is briefed from, by section. Where they conflict, this plan wins; §2.2 lists every change and why. Decisions are **FD1..FD17** (never confused with step ids F1..F8 or PRD LN-n).

---

## 1. Requirement

**Need.** The household pays a home loan, a car loan and several card EMIs (no-cost and interest-bearing). Today an EMI is typed in as a plain expense with nothing tying it to its loan, so "how much is left" is unknowable, and a card purchase converted to EMI is counted twice: once as the purchase and again as each instalment. Slice F makes a loan a first-class record, links every EMI to it, schedules upcoming EMIs through slice E's recurring engine, and takes a converted purchase out of spending so nothing is counted twice (PRD LN-1..LN-5).

**Done means:**
1. **Loan (LN-2).** The user creates a loan with a lender, an optional name, an optional loan-account fragment (four digits), the EMI amount, the first EMI date, and, when known, the tenure in months, the principal and the interest rate. A loan that started before the app records how many EMIs were already paid. Loans are edited, closed, reopened, deleted and restored; every change is audited.
2. **EMIs are linked expenses (LN-1).** An EMI is an ordinary expense (default category "Loan EMI") counted in budgets and spending, linked to its loan. Any expense can be linked to a loan, moved to another loan or unlinked, from the transaction's detail; each is audited.
3. **Progress (LN-3, INT-6).** A loan shows EMIs paid (count and amount, derived from linked live expenses plus the EMIs paid before tracking), EMIs left, the amount left to pay (`EMI × EMIs left`) and the last EMI date when the tenure is known, "unknown" otherwise. No amortisation maths.
4. **Schedule (LN-4).** A loan can have an EMI schedule: a monthly recurring rule of kind EMI that adds the EMI automatically or asks first. Upcoming and waiting EMIs appear in Home's Upcoming and the Recurring screen like any rule, and an EMI created from the schedule is linked to its loan automatically.
5. **Card EMI conversion (LN-5).** From a purchase's detail the user marks it "Converted to EMI" against an existing loan or a new one (prefilled from the purchase). A converted purchase stays in the list and search with a "Converted to EMI" chip but is excluded from spending totals, every budget, and the account balance; undoing the conversion brings it back. All audited.
6. **Screens.** A Loans screen (from More), a loan form, a loan detail (progress, next EMI, EMIs, converted purchase, history), loan actions on the transaction detail, the "Converted to EMI" chip on transaction rows, and an "EMI" badge on EMI rules in the Recurring screens.
7. **Gates.** `./gradlew check` is green with ≥ 90% coverage on `:core:ledger`, `:core:recurring` and `:core:budget`. The v8 → v9 migration passes on the JVM and on the encrypted file on `pft35`. Nothing logs an amount, a name, a fragment or a date.

**Out of scope.**
- **M1b and later:** discovering loans from SMS or email and resolving them by lender + fragment (AD-2, AD-5); matching an incoming EMI debit to the schedule (LN-4 second sentence, R-4, X-3); outstanding amounts from statements as balance observations (LN-3 second sentence, L-10); notifications.
- **Not built:** amortisation (outstanding principal, interest split, prepayment maths; M1a §3.2 item 7); person-to-person lending (PRD §2 non-goal); a loan as an account type (M1a Q1); a Loan chip in the transaction add form or the transaction filter (§12 Q6); loans in the Cashew import (slice I); statistics (roadmap R-5).
- **Slice G:** goals (v11; v10 is F5d's `recurring_rule.anchor_day`).

## 2. Current state

### 2.1 What F plugs into (reuse as is)

**Core ledger** (`core/ledger/src/main/kotlin/dev/imagh/pft/ledger/`)
- `SystemCategory.LOAN_EMI` (`category/SystemCategory.kt:10-11`) is seeded as "Loan EMI" (`category/DefaultCategories.kt:68`), cannot be archived or deleted (`LedgerError.SystemCategoryProtected`, `validation/LedgerError.kt:109-110`), and is found by `CategoryRepository.bySystemKey`. Its KDoc already names slice F.
- `LedgerTransaction` (`transaction/LedgerTransaction.kt`) has **no init block and no loan field**; `budgetIds` is the last field, defaulted. Its KDoc says only `TransactionService` and `TransferService` build it.
- `TransactionService` (`transaction/TransactionService.kt:59-66`) has **six constructor parameters and nine functions** (seven public, `legsWith`, `write`): detekt allows six and ten (digest `data-and-core.md`, "Keep entity services under 11 functions"). Its `edit` builds the new row with `old.copy(...)` (`:141-151`), so a field it does not name is kept; it lets EXPENSE and INCOME swap (`:117-118`).
- `Provenance` (`transaction/Provenance.kt`) carries state, source and audit source for generated transactions.
- `Totals.of(entries, filter, scope)` (`query/Totals.kt`) adds up expense and income for the month list, the Home hero and day totals; `SpendingQueries.spendingBetween` (`query/SpendingQueries.kt:9-22`) is what every budget counts (AUTO and MANUAL, `core/budget/.../BudgetProgressService.kt:161`, `BudgetCalculator.kt:146`).
- `AnchoredDates.monthsFrom` (`time/AnchoredDates.kt`), `NameBasedId`, `Uuid7`, typed ids in `ids/Ids.kt` (last is `OccurrenceId`, `:131`).
- `Validation.requireName/requireOptionalName/requireAmount/requireLive/requireNotDeleted` (`validation/Validation.kt:22-106`); `AccountRules.requireMaskedIdentifier` (`account/AccountRules.kt:23`, exactly four ASCII digits, `InvalidMaskedIdentifier`).
- `AuditQueries` has `forTransaction`, `forBudget`, `forRecurringRule` (`audit/AuditQueries.kt:18-36`); `RecordNames(accounts, categories, tags)` (`query/RecordNames.kt:22-34`).
- Test fixtures: `LedgerTestKit`, `InMemoryEntityRepository` (runs `AuditFieldsCheck`), `InMemoryTransactionRepository`, `InMemorySpendingQueries(transactions, lines)` (`testFixtures/.../fakes/InMemorySpendingQueries.kt:19-22`), `shouldHaveAudited`, `TestClock`.

**Core recurring** (`core/recurring/src/main/kotlin/dev/imagh/pft/recurring/`)
- `RuleKind { RECURRING, SUBSCRIPTION }` (`RuleKind.kt`); `RecurringRule` fails closed in `init` (`RecurringRule.kt:69-78`).
- `RecurringService(runner, writer, stores, templateCheck, ids)` has **nine functions** (eight public + `setStatus`, `RecurringService.kt:51-204`); `cancel` and `resume` already do what closing and reopening a loan need (`:135-179`).
- `RecurringCatchUp(runner, writer, stores, transactions, transfers)` (**five** parameters, `RecurringCatchUp.kt:52-58`) writes each date in its own `runner.inTransaction`; `createTransaction` (`:205-226`) is the one place a generated transaction is written; an AUTO date the ledger refuses with `NotFound/Deleted/Archived/KindMismatch` waits as a blocked PENDING occurrence (`:190-198`, `:309-313`).
- `RecurringTemplateCheck.requireNew` checks a new account, category or tag; `RecurringLimits.MAX_PAST_START_DAYS = 366`.

**App** (`app/src/main/kotlin/dev/imagh/pft/app/`)
- Room: `PftDatabase.VERSION = 8`, `Migrations.MIGRATION_7_8` and `ALL` (`data/Migrations.kt:349`, `:408-409`). **No migration has used `ALTER TABLE` yet.** `ledger_transaction` declares its FKs and indexes on the entity (`data/transaction/LedgerTransactionEntity.kt:31-43`) and is the FTS4 content table of `transaction_fts`.
- `RoomTransactionQueries` serves `month`, `search`, `recent`, `accountBalances` (`dao.directionTotals()`, `:93-104`) and `spendingBetween` (the same `read` with an expense-only filter, `:115-119`); `LedgerTransactionMapper.toModel(row, budgetIds)` is the one row → model mapper.
- `AuditDao` already has a generic `(entity_type, entity_id)` query (`data/audit/AuditDao.kt:18`).
- `AppServices` builds the graph (`di/AppServices.kt`; `recurringCatchUp` at `:239`).
- UI blocks: `EntityListScreen`, `EntityRow` (`badge`, `progressNote`), `StatusChip`, `ProgressMeter`, `MoneyText`, `EditFormScaffold`, `launchSave`, `NameField`, `AmountField`, `DateField`, `SelectField`, `SegmentedChoice`, `PftBottomSheet`, `AccountPicker`, `CollapsingHeaderScaffold`, `GroupedSection`, `FactsSection`, `BottomActionBar`, `UndoDeleteSnackbar`, `AuditHistoryList`, `HistoryRows.kt` (all `ui/common/`); `ConfirmSheetDriver` + `ConfirmOccurrenceSheet` (`ui/recurring/`); `MoreScreen` rows (`ui/more/MoreScreen.kt:65-66`); `LedgerErrorMapping.kt` (exhaustive `when`); `LogEvent.EntityKind`/`EntityAction` (`log/LogEvent.kt:125`, `:149`).
- ASCII digit parsing is **already copied twice** (`ui/budgets/BudgetEditRules.kt:119`, `ui/recurring/RecurringEditRules.kt:128`); the loan form would be a third (FD13).
- `RuleKind` is matched exhaustively in the app at `ui/recurring/RecurringEditFields.kt:66-69` and `ui/recurring/RecurringEditRules.kt:50-51`, so adding `EMI` breaks the app build until those branches exist.
- `TransactionHistoryMapper` lists the audit columns it shows (`ui/transactions/TransactionHistoryMapper.kt:52-53`) and drops others (`:160`), so new transaction audit keys are invisible until F7a names them.

### 2.2 Review findings: what changes against the earlier plans

| # | Earlier text | Finding against the code | This plan |
|---|---|---|---|
| 1 | M1a F1: `LoanService.linkEmi`, `markConverted` | `LoanService` would pass ten functions with lifecycle plus links | links are their own class **`LoanLinks`** (FD5) |
| 2 | M1a §3.2 item 7: links on the transaction | `TransactionService` is at six parameters and nine functions, so it cannot take a loan repository or three link methods | the two columns stay on `ledger_transaction` (FD4) but are written by `LoanLinks` through `AuditedWriter.update`, changing only those two fields; `TransactionService.edit` keeps them and refuses a type change while one is set |
| 3 | M1a §4 v9: `loan` with `status` | a status enum plus a date is two columns for one fact | `closed_on` date, null while open (FD2) |
| 4 | M1a §4 v9: loan fields | nothing records EMIs paid before the app; a 2019 home loan would show "0 of 240" and its schedule would start in 2019 | `emis_before_tracking` (an opening checkpoint, as an account's opening balance) and the schedule starts after them (FD2, FD10, §12 Q3) |
| 5 | M1a §4 v9: `lender` only | two loans from one bank (home, car) need telling apart | optional `name`; the title is name, else lender (FD2, §12 Q10) |
| 6 | M1a F1: `LoanScheduleService` composes `LoanService` and `RecurringService` | `RecurringService` (nine functions) refuses nothing about EMI rules and has no room for EMI writes | `RecurringService` refuses edit, delete and restore of an EMI rule; a new **`EmiRuleWriter`** writes them; `LoanScheduleService` composes `LoanService`, `LoanLinks`, `RecurringService` and `EmiRuleWriter` (FD9-FD11) |
| 7 | M1a F1: "an EMI confirmed from the rule is auto-linked" | the only write point is `RecurringCatchUp.createTransaction` | AUTO and confirm both link there, in the date's transaction (FD12) |
| 8 | D forward note: "not neutralised" in `spendingBetween` | `Totals` (Home hero, Transactions banner, day totals) and account balances count the purchase too | exclusion from `Totals`, `spendingBetween` **and** balances (FD6, §12 Q2) |
| 9 | M1a F2: one Room PR | model fields on existing tables (`LedgerTransaction`, `RecurringRule`) fail `RoomAuditColumnsTest` until their columns exist | the fields, `RuleKind.EMI` and v9 land together in F2; loan logic before (F1) and after (F3a..F5b) |
| 10 | M1a F3: one UI PR | several sessions' work | F6a..F8 (§6) |
| 11 | C `:45`: Loan chip | the loan detail lists its EMIs | no chip in F (§12 Q6) |

## 3. Design & decision

**FD1 — Where things live.** No new module. `:core:ledger` gains package `loan/` (`Loan`, `LoanDraft`, `LoanEdit`, `LoanRepository`, `LoanService`, `LoanLinks`, `LoanProgress`, `LoanOverview` and its result types, `LoanLimits`) and `LoanId` in `ids/Ids.kt` (M1a §3.1: loans stay in the ledger). `:core:recurring` gains `RuleKind.EMI`, `RecurringRule.loanId`, `EmiSchedule`, `EmiRuleWriter` and `LoanScheduleService`, because only it may depend on both the ledger and recurring. Direction is unchanged: `money ← ledger ← {budget, recurring}`, `app → all`.

**FD2 — The loan.** `Loan(meta, lender, name, accountFragment, emiAmount, firstEmiDate, tenureMonths, emisBeforeTracking, principal, interestRateBps, closedOn) : LedgerEntity`.
- `lender`: required, trimmed, ≤ `LedgerLimits.MAX_NAME_LENGTH` (100). `name`: optional, same limit. **`displayName`** getter = `name ?: lender`; it is the title of every scheduled EMI.
- `accountFragment`: optional, through `AccountRules.requireMaskedIdentifier` (exactly four ASCII digits). Sensitive: never logged.
- `emiAmount`: `requireAmount`. `principal`: optional, `requireAmount`.
- `firstEmiDate`: the loan's first EMI ever (years `1..9999`).
- `tenureMonths`: optional, `1..LoanLimits.MAX_TENURE_MONTHS` (600).
- `emisBeforeTracking`: `0..` (< `tenureMonths` when known, ≤ 600 otherwise), default 0.
- `interestRateBps`: optional, `0..LoanLimits.MAX_RATE_BPS` (10 000 = 100%); 0 is a no-cost EMI. Integer basis points, never a float (INT-1).
- `closedOn`: null while open; **`isClosed`** getter.
- `auditFields()`: `lender`, `name`, `account_fragment`, `emi_amount`, `first_emi_date`, `tenure_months`, `emis_before_tracking`, `principal`, `interest_rate_bps`, `closed_on` (flat, named as the columns; digest `data-and-core.md`).
- `init` fails closed (fixed message, no content) on a negative `emisBeforeTracking`, `emisBeforeTracking ≥ tenureMonths`, a tenure or rate out of range, a non-positive amount.
- `LoanDraft.validated()` (pure) and `LoanEdit` (lender, name, fragment, EMI amount, tenure, principal, rate): **`firstEmiDate` and `emisBeforeTracking` are fixed at creation** (§12 Q4; they decide the schedule's dates). Names are not unique. Loans are closed, not archived (`archived_at` stays null).

**FD3 — `LoanService(runner, writer, loans: LoanRepository, ids)`**: `create(draft)`, `edit(id, edit)`, `close(id, today)` (open → `closedOn = today`; closed: no-op), `reopen(id)` (closed → open; open: no-op), `delete`, `restore`, `get(id)`. Seven functions. Every write audited through `AuditedWriter`; a refusal writes no row and no audit entry. Linked transactions are never touched by any of these (a deleted loan's EMIs stay linked expenses; a deleted loan's converted purchase stays converted: §12 Q7). **The app calls `LoanScheduleService` (FD11) for lifecycle, never `LoanService` directly**: KDoc says so and the reviewer checks no `ui/` caller (as `createRecurring` in slice E). M1b's discovery will call `create`.

**FD4 — The links are two columns on `ledger_transaction`** (M1a §4 v9 kept): `loanId: LoanId?` (this expense is an EMI of that loan) and `neutralisedByLoanId: LoanId?` (this purchase was converted into that loan), both appended to `LedgerTransaction` with default `null` and audited as `loan_id` and `neutralised_by_loan_id`.
- New `LedgerTransaction.init` (fails closed): at most one of the two is set; either set ⇒ `type == EXPENSE`.
- **Why columns, not a link table:** the converted flag must reach `Totals` in core and every spend read. A column arrives with the row through the one mapper, with no join a read path could forget (the D3b lesson was about a join-table field). Slice E kept its link off the transaction because the occurrence row already existed (E §2.2 item 2); a manual or M1b-captured EMI has no other row to hold its link. §12 Q1.
- `TransactionService.edit` keeps both fields (its `old.copy` does not name them) and, **before** the copy, refuses `valid.type != EXPENSE` while either is set with the new `LedgerError.LoanLinked` ("Unlink it from its loan first"). No new parameter or function.
- `TransferService` never sets them; delete and restore leave them as they are.

**FD5 — `LoanLinks(writer, transactions: TransactionRepository, loans: LoanRepository)`** (three parameters; built in F3a, see its "As built") in `loan/`, the only writer of the two fields:
- `linkEmi(transactionId, loanId, source: AuditSource = MANUAL)`, `markConverted(transactionId, loanId)`, `unlink(transactionId)`. Each is one audited UPDATE of the transaction (all checks run inside the writer's one transaction, so no `runner`) (entity `ledger_transaction`), through `writer.update(transactions, id, source) { it.copy(...) }`; amount, lines and payment facts are untouched, so the sum invariant is not in play.
- Rules: the transaction is live (`NotFound`/`Deleted`); a transfer leg is `IsTransfer`; an income is the new `LedgerError.NotLinkable` ("Only an expense can be linked to a loan"); the loan is live (`NotFound`/`Deleted`; a **closed** loan may be linked, for a last EMI recorded late); `linkEmi` on a converted purchase and `markConverted` on an EMI are `LoanLinked`; the same link again is a no-op (nothing written); linking to another loan moves it (one UPDATE); `unlink` of an unlinked transaction is a no-op.
- `source` exists so catch-up can audit an unattended link as `RECURRING`; KDoc says only `:core:recurring` passes anything but MANUAL.
- `LedgerTransaction`'s KDoc is amended: `TransactionService` and `TransferService` write the payment facts and lines; `LoanLinks` writes only the two link fields.

**FD6 — A converted purchase leaves spending, budgets and the balance (LN-5).** It stays in the month list, search, Recent and its detail, with a "Converted to EMI" chip (F7b). An EMI is an ordinary expense everywhere (LN-1).
- `Totals.of` skips an entry whose transaction has `neutralisedByLoanId` (the Home hero, the Transactions banner and day totals all use it).
- `SpendingQueries.spendingBetween` contract: "never a converted purchase". Room: `TransactionQuerySql` adds the fixed fragment `t.neutralised_by_loan_id IS NULL` for the spending read only, through an internal flag on its match builder (not a user filter, no caller value in the SQL). Fake: `InMemorySpendingQueries` applies the same rule. Every budget (AUTO and MANUAL) is covered, since both count from this read.
- `accountBalances`: `TransactionQueryDao.directionTotals` adds `AND neutralised_by_loan_id IS NULL`, because the card issuer reverses the purchase and bills the EMIs instead (§12 Q2).
- The rule lives in these three places only; KDoc on each names the other two.

**FD7 — Progress (pure, `LoanProgress.of(loan, emis: List<LedgerTransaction>)`).** `emis` are the live transactions with `loanId == loan.id` (EXPENSE by FD4's invariant).
- `paidCount = emisBeforeTracking + emis.size`; `paidInApp = Σ amount` (exact arithmetic); `beforeTracking = emisBeforeTracking`.
- With a tenure: `leftCount = max(0, tenure − paidCount)`, `leftToPay = emiAmount × leftCount` (`Math.multiplyExact`), `lastEmiDate = AnchoredDates.monthsFrom(firstEmiDate, tenure − 1)`, `progressBps = min(10 000, paidCount × 10 000 / tenure)`, `allPaid = paidCount ≥ tenure`. Without one: all null, `allPaid = false`.
- An itemised EMI counts its whole amount (documented in the feature doc). Nothing is stored (INT-6).

**FD8 — Reads (`LoanOverview(runner, loans, transactions)`, one `runner.inTransaction` each, nothing written).**
- `lists(): LoanLists(open: List<LoanSummary>, closed: List<LoanSummary>)`, each `LoanSummary(loan, progress)`, by `Validation.nameKey(displayName)` then id.
- `detail(id): LoanDetail(loan, progress, emis, emiCount, converted)`: `emis` newest first, the newest `LoanLimits.DETAIL_ROWS` (24); `converted` the live purchases with `neutralisedByLoanId == id`. Null for an unknown or deleted loan.
- Backed by one new repository read, `TransactionRepository.linkedToLoan(loanId): List<LedgerTransaction>` (live, either column). The Room read **joins `budget_transaction`** like every other path that builds the model (digest `data-and-core.md`: `toModel(row, budgetIds)` has no default), with its own test.

**FD9 — The EMI kind (`:core:recurring`).** `RuleKind.EMI` ("a loan's monthly instalment, managed from the loan"; stored by name, so additive). `RecurringRule.loanId: LoanId?` (last, default null), audited `loan_id`; `init`: `kind == EMI ⇔ loanId != null`, and EMI ⇒ EXPENSE.
- `RecurringRuleDraft.validated` refuses `EMI` with the new `LedgerError.ManagedByLoan` ("Change this on its loan"): only `EmiRuleWriter` builds EMI rules.
- `RecurringService.edit`, `delete` and `restore` refuse an EMI rule with `ManagedByLoan` (a check inside the existing functions, no new function). `pause`, `resume`, `cancel` and every `RecurringCatchUp`/`RecurringOverview` operation treat it like any rule.
- `RecurringRuleRepository.rulesOfLoan(loanId): List<RecurringRule>` (deleted included).
- **Invariant:** a live EMI rule's loan is live, because only the loan's delete deletes the rule and only its restore restores it (FD11). Catch-up still fails closed if it is not (FD12).

**FD10 — `EmiRuleWriter(writer, stores: RecurringStores, templateCheck, categories: CategoryRepository, ids)`** (concrete; `RecurringService` has no room for three more functions, §2.2 item 6):
- `create(loan, schedule: EmiSchedule, today)`: `EmiSchedule(accountId, mode)`. The rule is `name = loan.displayName`, EXPENSE, `amount = emiAmount`, the account, category = `bySystemKey(LOAN_EMI)` (missing → `IllegalStateException`, fail closed), no tags, MONTHLY every 1, **`startDate = AnchoredDates.monthsFrom(firstEmiDate, emisBeforeTracking)`** (the first EMI not yet paid), `maxCount = tenure − emisBeforeTracking` or null, the mode, ACTIVE, `loanId`. A start more than `RecurringLimits.MAX_PAST_START_DAYS` before today is `InvalidRange` (the form says "Set how many EMIs were already paid"). `templateCheck.requireNew` checks the account. A loan with a live EMI rule already is `InvalidRange`.
- `sync(rule, loan, schedule)`: one audited UPDATE of `name`, `amount`, `max_count`, `account_id` (checked only when it changes) and `mode`; a no-op writes nothing. Already-created EMIs are not changed.
- `delete(rule)`, `restore(rule)`: tombstone and restore through `AuditedWriter`.
- Five parameters, five functions.

**FD11 — `LoanScheduleService(runner, loans: LoanService, links: LoanLinks, recurring: RecurringService, emiRules: EmiRuleWriter)`**, the app's entry for loans; each function is one `runner.inTransaction` (it nests):
- `create(draft, schedule: EmiSchedule?, convertedPurchase: TransactionId?, today)`: the loan, then its EMI rule when `schedule` is set, then `links.markConverted(purchase, loan)` when set. A refusal anywhere writes nothing.
- `edit(id, edit, schedule: EmiSchedule?)`: the loan, then `sync` of its live EMI rule (when `schedule` is set and a rule exists).
- `addSchedule(id, schedule, today)`: for a loan with no live EMI rule.
- `close(id, today)`: `loans.close` and `recurring.cancel` of its live rule. `reopen(id, today)`: `loans.reopen` and `recurring.resume` (E's rule: dates inside the closure are recorded as skipped, visible). §12 Q8.
- `delete(id)`: the loan and its live EMI rule; `restore(id)`: the loan and **every deleted EMI rule of that loan** (exact, because nothing else deletes an EMI rule).
- `scheduleOf(id): RecurringRule?`: the live EMI rule, for the loan detail.
- When all EMIs are paid nothing closes by itself (no silent state change); the detail offers "Close loan".

**FD12 — Catch-up and confirm link EMIs (LN-4).** `RecurringCatchUp` gains `links: LoanLinks` (sixth parameter, at detekt's limit). In `createTransaction`, for an EMI rule, after `transactions.createRecurring(...)` and **in the same date's transaction**: `links.linkEmi(id, rule.loanId, if (confirmed) MANUAL else RECURRING)`. Audit: the transaction's CREATE, its line's CREATE, then an UPDATE of `loan_id`, all with the same source. A link the ledger refuses (`NotFound`/`Deleted` loan) rolls the date back and is handled by the existing blocked path (an AUTO date waits as PENDING; a confirm is refused): never a half-linked EMI. No new `TemplateProblem` (FD9's invariant makes it unreachable through the services).

**FD13 — UI placement and screens** (built on the mockup, §12 Q9).
- **More → "Loans"** under "Recurring" (`MoreScreen.kt`); routes `loans`, `loans/detail?id=`, `loans/edit?id=&convert=` are direct children of `MAIN` beside the recurring routes, so the transaction detail and the Recurring screen can push them.
- **Loans screen** (`EntityListScreen`): open loans as `EntityRow`s (title = display name, supporting "₹25,000 a month · 36 of 240 paid" or "₹25,000 a month · 4 paid", trailing amount left to pay or nothing, `ProgressMeter` when the tenure is known, `badge` "All paid" when `allPaid`); closed loans in the collapsed second section with `StatusChip` "Closed". FAB → form. Subtitle "n open".
- **Loan form** (`EditFormScaffold` + `launchSave`, one `onChange(change)` entry, ≤ 6 parameters, ≤ 10 functions): lender, name, EMI amount (`AmountField`), first EMI on (`DateField`), tenure in months, EMIs already paid (create only; read-only facts on edit with the first EMI date), principal, interest rate (%), loan account last 4 digits; **EMI schedule** section: a switch "Track upcoming EMIs" (default on), "Pays from" (`AccountPicker`), "When due" (`SegmentedChoice` "Ask me first" (default, §12 Q11) / "Add automatically"), and a preview line "First EMI to track: 5 Jan · 3 past EMIs will wait for you". The rate uses `PaiseParser.parse` (the same grammar: digits, at most two decimals) and takes its `value` as basis points (`ui/loans/RateText.kt`, KDoc explains the reuse); `RateText` first refuses text containing `₹` or `,`, because `PaiseParser` strips a leading rupee sign and accepts grouping commas (`core/money/.../PaiseParser.kt:43-44`). Tenure and "EMIs already paid" use a promoted `ui/common/DigitsText.kt` (`parseBounded(text, range): Int?`), replacing the copies at `BudgetEditRules.kt:119` and `RecurringEditRules.kt:128` (CLAUDE.md §3.4; both old tests stay unchanged and green).
- **Loan detail** (`CollapsingHeaderScaffold(Dashboard)`): title display name, subtitle "HDFC Bank ··1234" (lender, fragment), hero EMI amount "a month"; `ProgressMeter` and "36 of 240 EMIs paid · ₹51,00,000 left · last EMI Mar 2046" (or "Tenure not set"); "Includes 36 EMIs paid before tracking" when non-zero; **Next EMI** row from the schedule (Confirm early / Skip through `ConfirmSheetDriver`, as the rule detail) or "Set up EMI schedule" when there is none; facts (`FactsSection`: Lender, Principal, Interest rate, First EMI, Tenure, Schedule "Pays from HDFC Savings · asks you"); **EMIs** (newest 24 as `TransactionRow`s, tap → transaction detail, "and n earlier"); **Converted purchase** (tap → transaction detail); **History** (F6d). `BottomActionBar(Edit)` with an overflow Close/Reopen and Delete (Undo through `UndoDeleteSnackbar` on the list).
- **Transaction detail** (expense only): a "Loan" fact ("EMI · Home loan" or "Converted to EMI · iPhone EMI", tap → loan detail; a deleted loan reads "deleted loan" and is not tappable); overflow actions **Link to a loan** (an unlinked expense), **Converted to EMI** (an unlinked expense), **Unlink from loan** (a linked one). Both link actions open `LoanPickerSheet` (`PftBottomSheet`: open loans by name; "Converted to EMI" adds **New loan from this purchase**, which opens the loan form with `convert=<id>`, prefilled: lender = the account's issuer or name, principal = the purchase amount, first EMI = the purchase date plus one month, pays from = the purchase's account).
- **Transaction rows** (month list, Recent, search, the loan detail): `StatusChip` "Converted to EMI" on a converted purchase (`TransactionRowMapper`, beside `needsReview`, `:110`). `TransactionRow` has **one** chip slot (`ui/common/TransactionRow.kt:95-97`, "Needs review"): when both apply, "Needs review" keeps the chip and "Converted to EMI" goes into the meta line in words (as E's inactive rule rows do for "Subscription", `RecurringRowMapper.kt:105-120`).
- **Recurring screens**: an EMI rule shows `badge` "EMI" (`RecurringRowMapper.kt:102`, `:120`; `RecurringDetailMapper.kt:156`); its detail's Edit opens the loan form and Delete is not offered; the rule form never offers EMI (`KIND_CHOICES` is explicit, `RecurringEditFields.kt:31`).

**FD14 — History.** `AuditQueries.forLoan(id)` returns the loan's own entries through the existing generic `AuditDao` query (`AuditDao.kt:18`): no new SQL. `ui/loans/LoanHistoryMapper` on `HistoryRows.kt`: "Created", "EMI ₹24,500 → ₹25,000", "Tenure 240 → 228 months", "Closed", "Reopened", "Deleted"/"Restored"; an unreadable value reads "unknown". Links show in each **transaction's** history (its own entity): `TransactionHistoryMapper` gains `loan_id` ("Linked to loan Home loan", "Unlinked from loan") and `neutralised_by_loan_id` ("Converted to EMI · iPhone EMI", "Conversion undone"), names through `RecordNames`, which gains `loans` (a fourth repository) and `loan(id)`.

**FD15 — Configuration (CLAUDE.md §3.5).** Static limits are typed constants in `LoanLimits` (ledger README): `MAX_TENURE_MONTHS = 600`, `MAX_RATE_BPS = 10_000`, `DETAIL_ROWS = 24`. Per-loan values and the schedule's mode are DB data, audited. No new setting.

**FD16 — Errors and logs.** New `LedgerError`s: `LoanLinked`, `NotLinkable` (F3a), `ManagedByLoan` (F2), each mapped in `LedgerErrorMapping.kt` (digest `data-and-core.md`); a form-level error maps to `null` and its string comes with the first UI that can show it (see the F2 and F3a "As built" notes). `LogEvent.EntityKind.LOAN`; `EntityAction.CLOSE`, `REOPEN`, `LINK_LOAN`, `UNLINK_LOAN`, `CONVERT` (numbers and enums only), added by the PR that first emits them, with `LogEventShapeTest` samples.

**FD17 — Abstraction check.** New interface: `LoanRepository` only (the core → Room persistence boundary every entity has; a Room implementation and an in-memory fake). New repository reads on existing interfaces: `TransactionRepository.linkedToLoan`, `RecurringRuleRepository.rulesOfLoan`. Everything else is concrete: `LoanService`, `LoanLinks`, `LoanOverview`, `EmiRuleWriter`, `LoanScheduleService`, the pure `LoanProgress`. Two shared blocks are promoted because a second or third consumer arrives: `ui/common/DigitsText` (budgets, recurring, loans) and `RecordNames.loan` (transaction history; loan names). `InMemoryLoanRepository` goes in `:core:ledger` testFixtures because ledger and recurring tests both use it. **Rejected:** a `loan_link` table (FD4); a generic "link a transaction to X" port (one kind of link until goals, which add their own column in G1); a loan account type (M1a Q1); amortisation.

## 4. Data model & schema

**v9 (F2), `MIGRATION_8_9`.** SQL copied from the exported `9.json`, never written from memory. No `CHECK` constraints (rules in core and the mappers). Dates are ISO `yyyy-MM-dd` text.

| Table | Change | Keys and indexes |
|---|---|---|
| `loan` (new) | `MetaColumns`; `lender TEXT NOT NULL`; `name TEXT NULL`; `account_fragment TEXT NULL`; `emi_amount INTEGER NOT NULL`; `first_emi_date TEXT NOT NULL`; `tenure_months INTEGER NULL`; `emis_before_tracking INTEGER NOT NULL`; `principal INTEGER NULL`; `interest_rate_bps INTEGER NULL`; `closed_on TEXT NULL` | PK `id` |
| `ledger_transaction` | `ALTER TABLE ... ADD COLUMN loan_id TEXT REFERENCES loan(id)`; `ADD COLUMN neutralised_by_loan_id TEXT REFERENCES loan(id)` | indexes on `loan_id` and `neutralised_by_loan_id`; the entity declares both `ForeignKey`s (Room default actions) |
| `recurring_rule` | `ADD COLUMN loan_id TEXT REFERENCES loan(id)` | index on `loan_id` |

- **`ALTER TABLE`, not a rebuild.** `ledger_transaction` is the FTS4 content table; a rebuild would renumber `rowid`s and need an FTS `rebuild` (digest `data-and-core.md`). `ADD COLUMN` with a `REFERENCES` clause and a NULL default is allowed with foreign keys on; Room drops and recreates its FTS sync triggers around migrations, and this migration writes no content row, so no `rebuild`. `migrate8To9` must pass Room's schema validation (columns, indexes, foreign keys) through `MigrationTestSupport`; **if Room's validation refuses the column-level foreign key, the fallback is to declare those two columns without a `ForeignKey` (core enforces the loan's existence in `LoanLinks`), recorded in learnings. Never a table rebuild.** (§10.)
- **Mappers fail closed** (message names the column, never the value): a loan with a non-positive `emi_amount` or `principal`, a tenure, rate or `emis_before_tracking` out of FD2's ranges, an unparsable date; a transaction with both link columns set or a link on a non-expense; a rule whose `kind`/`loan_id` disagree.
- **Audit:** `loan` is an entity table in `AuditedTables`; the three new columns are audited keys of their tables (`RoomAuditColumnsTest`).
- **Canonical schema:** the core models are canonical; Room entities are DTOs.
- **Forward delta for G1:** v11, cut after F-final merges (F5d took v10: the anchor day, see the anchor-day plan; two branches cannot both take one version).

## 5. Flows

**Create a loan with a schedule.** `LoanEditScreen` → `LoanEditViewModel.save()` → `PaiseParser`/`RateText`/`DigitsText` at the UI boundary → `LoanScheduleService.create(draft, EmiSchedule(account, CONFIRM), null, today)` → `runner.inTransaction { LoanService.create → writer.create(loan); EmiRuleWriter.create → templateCheck.requireNew(account); writer.create(rule) }` → Room → SQLCipher. Two audit entries. If the schedule's start is today or earlier, the screen runs `catchUp` once after saving (as E's form does).

**An EMI falls due.** `ForegroundCatchUp` → `RecurringCatchUp.catchUp` → the EMI rule's missing date → `runner.inTransaction { AUTO: createRecurring(id, draft, false) → links.linkEmi(id, loan, RECURRING) → occurrence CREATED; CONFIRM: occurrence PENDING }`. Confirm from Needs you, Home or the loan detail: `confirm(...)` → `createRecurring(confirmed = true)` → `linkEmi(MANUAL)` → CREATED.

**Link a typed-in EMI.** Transaction detail → Link to a loan → `LoanPickerSheet` → `LoanLinks.linkEmi(txn, loan)` → one audited UPDATE.

**Convert a card purchase.** Transaction detail → Converted to EMI → pick a loan (`LoanLinks.markConverted`) or New loan from this purchase → prefilled form → `LoanScheduleService.create(draft, schedule, convertedPurchase = txn, today)`. The purchase leaves Home's spent, its budgets and the card balance at once (FD6); its row shows the chip.

**Loan progress.** Loans screen / detail → `LoanOverview.lists()` / `detail(id)` → `TransactionRepository.linkedToLoan(id)` → `LoanProgress.of(loan, emis)`; the detail also reads `LoanScheduleService.scheduleOf(id)` and `RecurringOverview.detail(ruleId, today)` for the next EMI.

## 6. Implementation steps (TDD-ordered)

**Conventions** (as E §6):
- Core tests are Kotest FunSpec: ledger under `core/ledger/src/test/kotlin/dev/imagh/pft/ledger/loan/`, recurring under `core/recurring/src/test/kotlin/dev/imagh/pft/recurring/`. `InMemoryLoanRepository` goes in `core/ledger/src/testFixtures/kotlin/dev/imagh/pft/ledger/fakes/` and joins `LedgerTestKit`.
- `LoanLinks`, `LoanScheduleService` and catch-up tests use the **real** ledger services over `LedgerTestKit`, and assert stored rows and audit entries, never calls.
- App JVM tests are Robolectric under `app/src/test/kotlin/dev/imagh/pft/app/` with `HostedComposeRule`, `awaitMain`, real in-memory Room through `RoomTestKit`, `PftDatabase.closeWhenIdle()`, a fixed clock, and `catchUp` called by the test (E ED14). Migration tests in `app/src/testDebug/.../data/MigrationTest.kt`.

**Every step:**
- **Start.** Read `docs/learnings/DIGEST.md` and the parts the phase touches (every code PR: `process.md`, `testing.md`; core and Room: `data-and-core.md`; F2 and any lockfile change: `build.md`; screens: `compose-ui.md`, `forms-and-lists.md`); run `graphify query` before reading source; check the step against the base branch (drift since this plan) and record any drift here first.
- **Tests.** Every Gradle test run through `python3 -I tools/agent/runner.py start <worktree> <tag> <gradle args>` (Bash timeout 600000; `runner.py wait <tag>` if still running); never `./gradlew` test tasks directly, never a `sleep` wait.
- **Proof.** See red first; mutation-check each guard with `runner.py mutate` against its one test class; refusal tests assert **no row and no audit entry**; exclusion tests assert the total or balance with and without the conversion.
- **Wrap-up.** New `*Samples.kt` prefixes go to `mustBeRemoved` (`app/build.gradle.kts`); a learnings entry; `graphify update .` when structure changed.

### Step F0 — Record this plan (docs only)
- **Edits:** this file; a pointer block under M1a §6 "Slice F" (`:402`) naming §6 here as the replacement for F1..F3; M1a §4 row v9 (`:176`: the `loan` columns of §4, `closed_on` instead of `status`, plus `recurring_rule.loan_id`); M1a PR row (`:474`); a note on C `:45` (Loan chip: §12 Q6); a learnings entry for §2.2.
- **Tier:** T0.

### Step F1 — The loan entity and its lifecycle. Uses FD1, FD2, FD3, FD7, FD15
- **Red:**
  - `LoanTest`: `init` fails closed for each FD2 range (`emisBeforeTracking` −1, equal to the tenure, tenure 0 and 601, rate −1 and 10 001); `displayName` is the name, else the lender; `auditFields()` complete via the fake's `AuditFieldsCheck`.
  - `LoanDraftTest` (pure): blank and long lender, long name, fragment "123" and "12a4" (`InvalidMaskedIdentifier`), zero and over-limit EMI and principal, rate 0 accepted (no-cost), year 10000 refused.
  - `LoanServiceTest`: `create` is one audited CREATE, attributed; `edit` audits only what changed, a no-op writes nothing, and cannot change the first EMI date or EMIs paid before; `close` sets `closedOn` (audited), again is a no-op; `reopen` clears it; `delete`/`restore` are audited tombstones; `get` of a deleted loan is null; every refusal writes no row and no audit.
  - `LoanProgressTest` (pure): 36 before + 2 linked of 240 → 38 paid, 202 left, `leftToPay = 202 × EMI`, last EMI 239 months after the first via `AnchoredDates` (a 31 Jan start clamps in February), 1 583 bps; no tenure → nulls; paid past the tenure → left 0, `allPaid`; amounts summed exactly. Property: `paidCount = before + emis.size` and `leftCount + paidCount ≥ tenure`.
  - App: none (nothing wired yet).
- **Green:** `core/ledger/src/main/kotlin/dev/imagh/pft/ledger/loan/{Loan,LoanDraft,LoanEdit,LoanRepository,LoanService,LoanProgress,LoanLimits}.kt`; `LoanId` in `ids/Ids.kt` (+ `IdsTest`); `InMemoryLoanRepository` in testFixtures; ledger README (`loan/`, `LoanLimits`).
- **Refactor:** none.
- **As built (F1):**
  - `LoanService(writer, loans, ids)` has three constructor parameters, not four: every write is one `AuditedWriter` call, so FD3's `runner` was unused (detekt) and is dropped. Later PRs construct it this way, including `AppServices` in F2.
  - Draft refusals reuse existing errors (`InvalidRange` for year, tenure, rate and EMIs paid; `AmountNotPositive` / `AmountTooLarge` for amounts); F1 adds no new `LedgerError`.
  - Close and reopen are audited UPDATEs of `closed_on` only, not new audit actions, so F6d's `LoanHistoryMapper` must read "Closed" / "Reopened" from a `closed_on` null-to-date / date-to-null change.
  - `LoanProgress.of` trusts the caller to pass the live linked expenses; it counts the list as given.

### Step F2 — Room v9 and the fields it carries. Uses §4, FD4 (fields and init only), FD9, FD16
- **Red:**
  - `MigrationTest.migrate8To9`: the `loan` table, the three new columns with their indexes and foreign keys; audit triggers and the eight FTS sync triggers survive; a v8 database with transactions and rules opens at v9 with every new column null and FTS search still finding an old title.
  - `data/loan/RoomLoanRepositoryTest`: a loan round-trips; each mapper fail-closed case names the column and no value.
  - `RoomTransactionMapperTest`: both link columns round-trip; both set, or a link on an income row, throws.
  - `data/recurring/RoomRecurringRuleRepositoryTest`: an EMI rule with `loan_id` round-trips; `kind = EMI` without `loan_id` (and the reverse) throws.
  - Core: `LedgerTransactionTest` (FD4 init: both set refused; a link on an income refused; `auditFields` has both keys); `RecurringRuleTest` (EMI ⇔ loan id; EMI is an expense); `RecurringRuleDraftTest` (EMI refused with `ManagedByLoan`); `RecurringServiceTest` (edit, delete and restore of an EMI rule refused, no row or audit; pause/resume/cancel work).
  - `RoomAuditColumnsTest` with `loan` registered; `LedgerErrorMappingTest` covers `ManagedByLoan`.
- **Green:** `app/src/main/kotlin/dev/imagh/pft/app/data/loan/{LoanEntity,LoanDao,LoanMapper,RoomLoanRepository}.kt`; `LedgerTransactionEntity` + mapper; `RecurringRuleEntity` + mapper; `PftDatabase` (`VERSION = 9`, entity, DAO, KDoc version list); `Migrations.MIGRATION_8_9` + `ALL`; `app/schemas/.../9.json`; `SampleDatabase`; `AuditedTables`; `AppServices` gains `loanRepository` and `loans`; core: `LedgerTransaction` fields + init + KDoc, `RecurringRule.loanId` + init, `RuleKind.EMI`, the `ManagedByLoan` checks; app: the `RuleKind.EMI` branches (`RecurringEditFields.kt:66-69` label "EMI", `RecurringEditRules.kt:50-51` unreachable for EMI, documented), `LedgerErrorMapping.kt` + string.
- **Instrumented:** `EncryptedMigrationTest` + `EncryptedDatabaseTest` together on `pft35`; they must fail with "A migration from 1 to 9 was required but not found" when the migration is removed.
- **Refactor:** none.
- **As built (F2):**
  - `ManagedByLoan` maps to `null` in `LedgerErrorMapping.kt`, not to a string as FD16 says: it is a form-level error with no field to show it on, and it is unreachable until F8, which adds the "managed from its loan" text.
  - The plan's §4 fallback (no foreign key on the two transaction columns) was not needed; `ALTER TABLE ... ADD COLUMN ... REFERENCES loan(id)` passes Room's validation.
  - `LedgerErrorMappingTest` and `RecurringServiceTest` do not exist, so the coverage is `FieldStateTest` and `RecurringServiceEmiTest`.
  - `LoanRepository.allLive` was added (interface, fake and Room), as carried from F1.
  - The two instrumented tests (`EncryptedMigrationTest`, the `EncryptedDatabaseTest` additions) are written and were run on `pft35` (16 tests, 0 failures); with `MIGRATION_8_9` removed from `Migrations.ALL` they fail with "A migration from 1 to 9 was required but not found".
- **Carried from F1:** `LoanRepository` needs `allLive(): List<Loan>` (live loans, any order) on the interface, the fake (`InMemoryLoanRepository`) and the Room implementation, because F4's `LoanOverview.lists()` needs it and FD8 lists no such read.

### Step F3a — Links. Uses FD4, FD5, FD16
- **Red:**
  - `LoanLinksTest` (real `TransactionService` over `LedgerTestKit`): `linkEmi` sets `loan_id` in one audited UPDATE with the given source; again is a no-op; to another loan moves it; on a closed loan works; on a deleted loan is `Deleted("loan")`; on a transfer leg `IsTransfer`; on an income `NotLinkable`; on a deleted transaction `Deleted`; on a converted purchase `LoanLinked`. `markConverted` mirrors it (on an EMI: `LoanLinked`). `unlink` clears either; on an unlinked one is a no-op. Every refusal: no row change, no audit. Amount and lines are unchanged after every link (read back).
  - `TransactionServiceLoanGuardTest`: editing a linked expense keeps its link (amount, title, lines changed); changing it to income is `LoanLinked` with nothing written; an unlinked expense still swaps to income; delete and restore keep the link.
  - `TransactionRepository.linkedToLoan`: fake (`InMemoryTransactionRepository`) and Room (`RoomTransactionRepositoryTest`): live rows with either column, deleted ones left out, **`budgetIds` filled** (a linked expense assigned to a MANUAL budget reads back its assignment).
  - `LedgerErrorMappingTest`: `LoanLinked`, `NotLinkable`.
- **Green:** `loan/LoanLinks.kt`; the guard in `TransactionService.edit`; `TransactionRepository.linkedToLoan` + fake + `RoomTransactionRepository` + one `TransactionDao` `@Query` (bound argument) joined to `budget_transaction`; `AppServices.loanLinks`; errors + mapping.
- **Refactor:** none (`TransactionService` stays at nine functions).
- **As built (F3a):**
  - `LoanLinks(writer, transactions, loans)` has three constructor parameters, not four: every check runs inside the writer's one `AuditedWriter.update`, so FD5's `runner` was unused and is dropped. F5a/F5b and `AppServices` construct it this way (`AppServices.loanLinks`; no `ui/` caller yet, F7a's transaction detail will call it).
  - `linkedToLoan` has **two** `TransactionDao` queries, not one: the rows, and the `budget_transaction` rows through a plain `JOIN` on the same predicate (not `IN (:ids)`: an open-ended loan has no bound on its EMIs), both in one `runner.inTransaction`.
  - `LoanLinked` and `NotLinkable` are form-level: they map to `null` in `LedgerErrorMapping.kt` and carry no string yet (as `ManagedByLoan`). The mapping check is in `FieldStateTest`, not a `LedgerErrorMappingTest` (none exists); the user text comes with F7/F8.
  - Opposite-link order: transaction live, transfer leg, income, loan live (a closed loan is linkable), opposite link; `unlink` works even when the loan is deleted.
  - Status: **built** (full `check` 7994 tests, 0 failed).

### Step F3b — Converted purchases leave totals, budgets and balances. Uses FD6. Parallel with F3a
- **Red:**
  - `TotalsTest`: a converted expense adds nothing to `expense`, with and without a line filter; an EMI counts.
  - `InMemorySpendingQueriesTest`: the converted purchase is absent; an EMI is present.
  - `RoomSpendingQueriesTest`: the same over Room, with more rows than `SearchPage.FETCH_ROWS` (the read is uncapped); an itemised converted purchase adds none of its lines.
  - `RoomBudgetIntegrationTest`: an AUTO budget on its category and a MANUAL budget it is assigned to both drop by its amount once it is converted, and rise again after `unlink`.
  - `TransactionTotalsIntegrationTest`: the month's expense total drops by the amount; the month list still holds the row.
  - `AccountBalanceIntegrationTest`: the card balance excludes it; unlink restores it; an EMI on the card counts.
- **Green:** `Totals.of`; `TransactionQuerySql` spending flag; `RoomTransactionQueries.spendingBetween`; `TransactionQueryDao.directionTotals`; `InMemorySpendingQueries`; KDoc on all three (FD6).
- **Refactor:** none.
- **As built (F3b):**
  - The spending variation is an enum, `TransactionQuerySql.Reads { LISTING, SPENDING }` (constant fragment `NOT_CONVERTED`), not a Boolean flag: detekt forbids another branch or helper in `TransactionQuerySql`, and the enum keeps every SQL string a constant.
  - No extra sum was found: balances use only `directionTotals`, so the exclusion is in exactly three places (`Totals.of`, `spendingBetween`, `directionTotals`).
  - The budget detail's entry list also drops the converted purchase (it reads `spendingBetween`).
  - Q7 is covered at read level (`RoomBudgetIntegrationTest`): after `kit.loans.delete(loan)` the converted purchase stays out of the balance, the month total and both budgets, and the EMI still counts.
  - Mutation list (all killed): `Totals.of` skip; `Totals.of` also skipping EMIs; the `InMemorySpendingQueries` rule; the SQL fragment removed or widened to EMIs; the `directionTotals` fragment removed or widened to EMIs; the `LISTING` default flipped to `SPENDING`; a "deleted loan counts again" filter in the spending SQL and in `directionTotals`.
  - Status: **built** (full `check` count: see PR).

### Step F4 — Loan reads. Uses FD7, FD8
- **Red:** `LoanOverviewTest`: `lists` puts open and closed loans in their sections, ordered by name key then id, each with its progress; `detail` holds the newest 24 EMIs newest first with the total count, the converted purchase, and the progress counting only live linked expenses (a deleted EMI drops out, a restored one returns); `detail` of a deleted loan is null; a read writes nothing.
- **Green:** `loan/{LoanOverview,LoanLists,LoanSummary,LoanDetail}.kt`; `AppServices.loanOverview`.
- **Refactor:** ledger README "Public interface" complete for `loan/`.
- **As built (F4):** the reads split `linkedToLoan` by column in core; progress counts the full EMI list before the 24-row cut.
  - Status: **built** (full `check` green: 8040 tests, 0 failed).

### Step F5a — The EMI schedule. Uses FD9, FD10, FD11
- **Red:**
  - `EmiRuleWriterTest`: a 240-month loan with 36 paid before, first EMI 5 Jan 2023 → an EMI rule starting 5 Jan 2026, `maxCount` 204, category Loan EMI, name = display name, the chosen account and mode; a start more than 366 days back is `InvalidRange`; an archived account is `Archived`; a second rule for the same loan is `InvalidRange`; `sync` after an EMI and tenure change updates amount and count in one UPDATE, a no-op writes nothing.
  - `LoanScheduleServiceTest`: `create` with a schedule writes the loan and the rule; a refused rule leaves **no loan** either; `create` with `convertedPurchase` converts it in the same transaction (a refused conversion leaves nothing); `close` cancels the rule since today and `reopen` resumes it with the closed dates recorded as skipped; `delete` tombstones both and `restore` brings both back; `addSchedule` on a loan with none; `scheduleOf` returns the live rule.
  - `RecurringRuleRepository.rulesOfLoan`: fake and Room (`RoomRecurringRuleRepositoryTest`), deleted rules included.
- **Green:** `core/recurring/src/main/kotlin/dev/imagh/pft/recurring/loan/{EmiSchedule,EmiRuleWriter,LoanScheduleService}.kt`; `rulesOfLoan` (repository, fake, Room DAO query); `AppServices.emiRules`, `loanSchedules`; recurring README.
- **Refactor:** none.
- **As built (F5a):**
  - `edit(schedule = null)` still syncs name, amount and count of an existing rule (FD11 says "when schedule is set"); with no rule, `edit` never creates one (`addSchedule` does).
  - `addSchedule` on a closed loan is `InvalidRange`, on a deleted loan `NotFound`; `close` on a deleted loan reports `Deleted` (in the KDoc).
  - `reopen` resumes the rule only if the loan was actually closed, so a paused rule stays paused.
  - `EmiRuleWriter.ofLoan(loanId)` is the fifth function (sorted by id, deleted included). `sync` throws `IllegalArgumentException` (fixed message) for another loan's rule; `create` with no Loan EMI category throws `IllegalStateException`.
  - `requireStartNotTooOld` in `RecurringRuleDraft` went from private to internal, body unchanged.
  - `restore` restores every deleted EMI rule of the loan, as FD11 says. A second live rule is unreachable through the app: `create` refuses it and a deleted loan takes no new rule.
  - **Forward notes.** F6b/F6c: `InvalidRange` has three meanings in `addSchedule` (start too old, a live rule exists, loan closed); show "Set how many EMIs were already paid" only for the first. F6c: `addSchedule` ignores EMIs already linked to the loan (e.g. a 12-month loan, first EMI 5 Jan 2026, 0 paid before, three manual EMIs linked Jan-Mar, `addSchedule` on 10 Apr builds a rule from 5 Jan with count 12, so catch-up would duplicate Jan-Mar and progress would reach 15 of 12; once the start is more than 366 days back it is refused for good, because paid-before EMIs are fixed, Q4). This needs a decision before F6c (for example, start after the latest linked EMI, or count the linked EMIs). **Resolved in F6c (owner decision 2026-12-18, §12 Q13): `addSchedule` starts the rule after the EMIs already there, by count** (see "As built (F6c)"). F8: the Recurring screens may resume a cancelled EMI rule while its loan is closed, and `reopen` resumes a rule the user paused or cancelled before closing: decide there.
  - Month-end EMI day: dates drift on the 29th to 31st when the start month is shorter (31 Oct 2025, 4 paid, starts 28 Feb 2026 and stays on the 28th); pinned by a test, owner decision in §12 Q12 (answered: fixed in F5c/F5d).
  - Status: **built** (full `check` count: see PR).

### Step F5b — Catch-up and confirm link EMIs. Uses FD12
- **Red** (`RecurringCatchUpEmiTest`, real ledger over `LedgerTestKit`; then Room):
  - an AUTO EMI rule three months back → three UNVERIFIED EMIs, each with `loan_id` set, a CREATED occurrence each, audit source RECURRING throughout (CREATE, line CREATE, `loan_id` UPDATE); the loan's progress counts three; a second run writes nothing.
  - CONFIRM: PENDING; `confirm` → a VERIFIED EMI linked to the loan, audit MANUAL.
  - a loan deleted directly through `LoanService` (bypassing FD11) → the AUTO date waits blocked, no transaction, no half link; confirm is refused with `Deleted("loan")` and writes nothing.
  - `RoomRecurringIntegrationTest`: over Room, an EMI generated by catch-up shows in `LoanOverview.detail` and in an AUTO budget on Loan EMI; concurrent catch-ups leave one linked EMI per date.
- **Green:** `RecurringCatchUp` gains `links` and links in `createTransaction`; `AppServices.recurringCatchUp`.
- **Refactor:** `RecurringCatchUp` stays at ≤ 10 functions.
- **As built (F5b):**
  - `RecurringCatchUp` takes `links: LoanLinks` as its sixth parameter and has 9 functions. For an EMI rule, `linkEmi` runs right after `createRecurring`, inside the date's own transaction, so there is never a half-linked EMI. The source is RECURRING for AUTO catch-up and MANUAL for a confirm.
  - A refused link (the loan deleted directly through `LoanService`, bypassing FD11) rolls the date back whole: an AUTO date waits as PENDING through the existing blocked path; a confirm is refused with `LedgerError.Deleted("loan")` and writes nothing.
  - Audit per EMI: the transaction CREATE, the line CREATE, then an UPDATE whose changes are only `loan_id`, all with the same source. A rule's own CREATE audit also carries `loan_id`, so a "no loan_id entry" assertion filters on `entityType == "ledger_transaction"`.
  - Closed loans stay linkable: catch-up writes and links the dates a cancelled rule owed up to the closing day, and a confirm after closing links (a late last EMI). Pinned by tests.
  - **Deviation:** the Room tests are a new file, `RoomRecurringEmiIntegrationTest`, not `RoomRecurringIntegrationTest`: that file's QueryWorld creates its own categories, which clash with the seeded Loan EMI. It includes a gated race test: a `StaleOccurrences` holds both runs until each has read no rows, leaving one linked EMI per date. The core class is `RecurringCatchUpEmiTest`.
  - **Not backfilled:** EMIs created by an F5a-only build (the integration branch between F5a and F5b) were never linked and nothing links them later; this matters only if that build was sideloaded.
  - **Forward note (F6c; resolved in F6c: no loan-specific text was needed, see "As built (F6c)"):** a confirm on a deleted loan surfaces as `Deleted("loan")`, but `LedgerErrorMapping` is exhaustive over error types, not the `what` string, so its user text is generic; give it a loan-specific text if the screens can reach it.
  - Status: **built** (full `check` count: see PR).

### Step F5c / F5d — The EMI anchor day (Q12). Added 2026-12-17
Planned in [`2026-12-17-m1a-slice-f-emi-anchor-day.md`](2026-12-17-m1a-slice-f-emi-anchor-day.md) (decisions AN1..AN9): **F5c** puts an optional anchor day (29..31) in `RecurrenceSchedule`, `OccurrenceEngine` and `AnchoredDates` (T2, no behaviour change for existing rules); **F5d** adds `recurring_rule.anchor_day` (Room v10, `MIGRATION_9_10`), the stored-row check, and `EmiRuleWriter` sets it when the start was clamped (T3). F6b waits for F5d. **F5d built 2026-12-18** (Room v10; see "As built (F5d)" in the anchor-day plan).
- **As built (F5c):**
  - Landed in three files: `AnchoredDates.monthsFrom(anchor, months, day = anchor.dayOfMonth)` (throws `IllegalArgumentException` outside 1..31), `RecurrenceSchedule.anchorDay: Int? = null` (canonical form checked in `validated()`), and `OccurrenceEngine`, which passes `anchorDay ?: start.dayOfMonth` for MONTHLY and YEARLY. No existing rule changes behaviour.
  - Decisions beyond the plan: `validated()` has two `if`s (detekt `ComplexCondition` caps three terms); each file holds a private max-day constant (31, detekt `MagicNumber`); two extra tests, a generator-sanity test for the anchored property tests and a (30 Apr, -1, 31) = 31 Mar `monthsFrom` case, because the plan's named (30 Apr, -2, 31) case passes under an "ignore the day" stub.
  - The `OccurrenceEngine` KDoc moved from the plan's `:23-27` reference: its MONTHLY and YEARLY lines now describe the anchor day.
  - Counts: `:core:ledger` 859 tests, `:core:recurring` 380 tests green; detekt, ktlint, coverage pass.

### Step F6a — Mockup, then the Loans screen. Uses FD13; §12 Q9
- **First (T0, owner review):** `docs/plans/2026-12-14-m1a-slice-f-loans-mockups.html` in the Cobalt look: Loans screen, form, detail, transaction detail loan actions and picker, the converted chip, the EMI badge. Build only after the owner approves (owner memory: look decisions are made on mockups).
- **Red:** `LoansFlowTest` (nav host, real Room, fixed clock): More → "Loans" opens the screen; an open loan reads its name, "₹25,000 a month · 38 of 240 paid" and its meter; a loan without tenure reads "· 2 paid" and no meter; a closed loan sits in the collapsed section with "Closed"; "All paid" badge at the tenure. `LoanRowMapperTest` (unit). Accessibility: each row reads name, paid state and amount once; every action ≥ 48dp.
- **Green:** `ui/loans/{LoansScreen,LoansViewModel,LoanRowMapper,LoanTexts}.kt`; `ui/nav/LoanRoutes.kt`, `Routes.LOANS*`; `MoreScreen` row; `LogEvent.EntityKind.LOAN`; strings. A symbol for the More row through `tools/material-symbols` in its **own commit** (digest `compose-ui.md`).
- **Phases:** state; screen; goldens; docs.

### Step F6b — The loan form. Uses FD2, FD10, FD13; §12 Q3, Q4, Q10, Q11
- **Red:**
  - `LoanEditFlowTest`: from the FAB, create "HDFC Bank, Home loan, ₹25,000, first EMI 5 Jan 2023, 240 months, 36 already paid, pays from HDFC Savings, ask me first" → listed with "36 of 240 paid", and Needs you holds the waiting EMIs since 5 Jan 2026; the preview reads "First EMI to track: 5 Jan 2026"; "EMIs already paid" 240 and tenure 601 refused inline; a rate "8.555" refused, "0" accepted; fragment "12a4" refused; schedule off → no rule; a start older than a year shows "Set how many EMIs were already paid" on that field; on edit, the first EMI and EMIs already paid are read-only facts, and changing the EMI amount writes one loan UPDATE and one rule UPDATE.
  - `LoanEditViewModelTest`: each `LedgerError` lands on its field; an unexpected exception shows the fixed message, keeps the text, logs `EntitySaveFailed(kind = LOAN)` only.
  - `DigitsTextTest`; `BudgetEditRules` and `RecurringEditRules` tests unchanged and green after they move to it.
- **Green:** `ui/loans/{LoanEditScreen,LoanEditViewModel,LoanEditUiState,LoanEditRules,LoanScheduleFields,RateText}.kt`; route `loans/edit?id=`; `ui/common/DigitsText.kt`.
- **Phases:** state, rules and ViewModel; screen and goldens; docs.
- **As built (F6b):**
  - **No schedule on edit.** An edited loan that has no live EMI rule shows no schedule section and its save does not call `addSchedule` (only `edit`). **Forward note (F6c; resolved in F6c, see "As built (F6c)"):** its "Set up EMI schedule" must settle how it opens the form's schedule section, and the linked-EMI and start-date question from the F5a forward note (`addSchedule` ignores EMIs already linked to the loan).
  - **Fields.** "EMIs already paid" starts "0"; blank is Required (not zero). The tenure, on an edit, must exceed the stored paid count (the paid count is then a fact and is not checked); a new loan's paid count is 0 to tenure minus 1 (0 to 600 with no tenure). Tenure and paid are read by `DigitsText`, the rate by `RateText` over `PaiseParser` (a rupee sign or comma refused first).
  - **Catch-up.** `LoanEditViewModel` takes `RecurringCatchUp` as its sixth parameter and, after a saved **new** loan with a schedule, runs `catchUp(today, zone)` once and only then reports saved; an edit and a loan with no schedule run none. A failure logs `RecurringCatchUpFailed` and does not undo the save.
  - **`InvalidRange` is told apart after the call**, only when creating, tracking is on and the start is before `today - 366` days (`startsTooLongAgo`): then `FieldError.SetEmisPaid` on "EMIs already paid"; any other `InvalidRange` is null (the generic failure).
  - **`LedgerError` to field** (`refusedBy`): blank or too long to the lender (or the name, told by the typed text), `InvalidMaskedIdentifier` to the digits, a non-positive or too large amount to the EMI (or the principal), `NotFound`/`Deleted`/`Archived` of an account to Pays from. `ManagedByLoan`, `LoanLinked` and `NotLinkable` get no text here (F8 and F7a).
  - **Preview.** "First EMI to track: Jan 5, 2026" and "N past EMIs will wait for you / will be added now" use locale dates (`rememberDateFormatter`); the dates come from `OccurrenceEngine` over the schedule `EmiRuleWriter.create` builds.
  - **Promotions.** Core's `emiAnchorDay(firstEmiDate, start): Int?` is public and the one anchor rule for `EmiRuleWriter` and the preview; `DigitsText` moved to `ui/common/DigitsText.kt` (budget and recurring rules use it); `FactLine` moved to `ui/common/FormLines.kt` (was recurring's private `Fact`); recurring's `MODE_CHOICES`, `modeLabelRes`, `modeHintRes` are `internal` and reused. `FieldError.LoanFieldError` (`InvalidRate`, `SetEmisPaid`, two strings); `EntityKind.LOAN`; route `loans/edit?id=` (`convert=` is F7a's); the Loans FAB opens the form.
  - **`LoansFlowTest`** had one test flipped: the add button now exists, rows are still untappable until F6c (F6c made them tappable).
  - **Goldens (11):** `loan-edit-{empty,auto,schedule-off,confirm,edit,edit-no-schedule,errors}-light`, `loan-edit-{confirm,errors}-dark`, `loan-edit-{confirm,errors}-large-text-light`.
  - `TrackSwitch`'s label has an explicit `onSurface` colour because the golden harness surface fell back to black text in dark.
  - Status: **built** (full `check` count: see PR).

### Step F6c — The loan detail. Uses FD7, FD8, FD11, FD13
- **Red:** `LoanDetailFlowTest`: tapping a loan opens its detail (title, "HDFC Bank ··1234", hero, meter, "38 of 240 EMIs paid · ₹50,50,000 left · last EMI Dec 2042", "Includes 36 EMIs paid before tracking"); Next EMI → Confirm early through the sheet adds a linked VERIFIED EMI, and the EMIs list and the meter update; a loan with no schedule shows "Set up EMI schedule", which opens the form's schedule section; Close → "Closed", the schedule cancelled; Reopen; Delete → back to the list with Undo, and Undo restores the loan and its schedule; an unknown id in the route pops back with a fixed notice. `LoanDetailMapperTest` (unit): facts per field present or absent.
- **Green (as built):** core `emiRecurrence` and the count-based `addSchedule` (below); state `ui/loans/{LoanDetailUiState,LoanDetailReads,LoanDetailMapper,LoanDetailTexts,LoanDetailViewModel}.kt`; screen `ui/loans/{LoanDetailScreen,LoanDetailBody,LoanDetailActions,LoanDetailRoute}.kt`; routes `loans/detail?id=` and `loans/edit?id=&schedule=`; `LogEvent.EntityAction.CLOSE`, `REOPEN`.
- **Phases:** core (the schedule start); state; screen; goldens; docs.
- **As built (F6c):**
  - **Q13, a late schedule starts after the EMIs already there, by count (core).** `LoanScheduleService.addSchedule` computes `paid = emisBeforeTracking + LoanLinks.emiCount(loanId)` (live expenses linked by `loan_id`; a converted purchase, a deleted EMI and another loan's EMI are not counted) and passes it to `EmiRuleWriter.create(loan, schedule, today, linkedEmis = 0)`. The new public `emiRecurrence(firstEmiDate, tenureMonths, paid): RecurrenceSchedule` (`loan/EmiSchedule.kt`) is the one function behind the rule and the form's preview: start `monthsFrom(firstEmiDate, paid)`, anchor day, count `tenure - paid`. `paid >= tenure` is `InvalidRange` (a fourth meaning: all EMIs paid); the 366-day limit applies to the new start. This resolves the F5a forward note.
  - **`EmiRuleWriter.sync` fix.** It set the rule's count from `emisBeforeTracking`, which would have re-broken a late schedule on any loan edit. It now derives the rule's offset from the rule's own start (calendar months from the first EMI's month to the start's month; identical for rules created before) and a tenure edited to or below that offset is `InvalidRange` (the whole edit rolls back).
  - **The loan detail** (`ui/loans`). `LoanDetailViewModel` reads on demand in one transaction (`LoanDetailReads`), never patches state, runs close, reopen and delete through `LoanScheduleService` and reuses `ConfirmSheetDriver` unchanged (its third consumer); the sheet opens only for the schedule's next date. `LoanDetailMapper` is pure. `canSetUpSchedule = !closed && schedule == null && !allPaid`. Delete pops to the list with Undo (`LoansViewModel.restore`, because the list owns the Undo); an unknown id pops with the fixed notice "That loan no longer exists". Overflow (Close or Reopen, Delete) in the header like the rule detail; no Delete dialog (Undo is the safety).
  - **No-tenure and all-paid wording.** No tenure reads "2 EMIs paid · Tenure not set". All paid drops "₹0.00 left", shows the "All paid" chip and a "Close loan" row (nothing auto-closes).
  - **The form in schedule mode.** Route `loans/edit?id={id}&schedule={schedule}` (only the exact text `1` turns it on); `LoanEditViewModel.factory(..., scheduleMode)`; `LoanEditUiState.scheduleMode`, `linkedEmis`, `scheduleStartsAfter`, `scheduleTooOld`. The loan's fields are read-only facts, the title is **"Schedule EMIs"** (not "Set up EMI schedule": a 393dp header truncated that, and "EMI schedule" is the section heading, which TalkBack would say twice), and save is `addSchedule` alone, then catch-up once. `scheduleMode` is ignored (the ordinary edit form) for a loan with a rule, a closed loan or an all-paid one. The edit form's tenure rule on a loan with a rule is now `max(paidBefore, scheduleStartsAfter)+1..600`, so the form never sends a tenure core refuses. The too-long-ago refusal is `scheduleTooOld`: "The first EMI to track is too long ago to schedule." (the paid count is a fixed fact here, so the F6b "Set how many EMIs were already paid" is not offered).
  - **Resolved forward notes.** F5b's `Deleted("loan")` text: a confirm on a deleted loan finds its rule deleted too (FD11), so the sheet closes and the screen pops with the fixed notice; `Deleted("loan")` is reachable only by bypassing `LoanScheduleService`, so no loan-specific text was added. F6b's "how Set up EMI schedule opens the form" and the linked-EMI question: above.
  - **Promoted shared blocks.** `RecurringReturnedMessages` is now `ui/transactions/ReturnedMessages` (both list screens), `NextDate` is `NextDateRow`, `Chips` is `StatusChips`, `ActionText` is `internal`. The app's `emisBeforeSchedule` duplicates core's private calendar-month rule (flagged in its KDoc).
  - **Routes.** `Routes` is at detekt's `TooManyFunctions` limit, so `loanDetail(id)` and `loanEdit(id, schedule)` are top-level `internal` functions in `Routes.kt`. `LoansFlowTest`'s untappable-rows test was flipped: rows open the detail.
  - **Goldens (11):** `loan-detail-{schedule-light,schedule-dark,schedule-large-text-light,no-schedule-light,closed-light,all-paid-light,no-tenure-light,converted-light}`, `loan-edit-schedule-{light,dark,too-old-light}`. Known cosmetic nits left: the shared `ActionText` row text sits about 3dp above centre, and the Schedule fact wraps "asks / you".
  - **Forward notes.** F6d adds the History section to this detail (the body has room after the EMIs). F8: the Recurring screens may resume a cancelled EMI rule while its loan is closed, unchanged by F6c. F7a: the transaction rows in the detail open the transaction detail, where its loan actions land.
  - Status: **built** (full `check` count: see PR).

### Step F6d — Loan history. Uses FD14; INT-2
- **Red:** `RoomAuditQueriesTest.forLoan`: the loan's entries in `(at, id)` order and none of another loan's. `LoanHistoryMapperTest`: "Created", "EMI ₹24,500.00 → ₹25,000.00", "Tenure 240 → 228 months", "Closed", "Reopened", an unreadable value "unknown".
- **Green:** `AuditQueries.forLoan` + `RoomAuditQueries` (existing generic DAO query); `ui/loans/LoanHistoryMapper.kt` on `HistoryRows.kt`; the detail's History section.
- **Phases:** query and mapper; section; docs.
- **As built (F6d):** status **built** (full `check` count: see PR).
  - `forLoan` is the existing generic `forEntity("loan", id)` under the sibling name (as `forBudget`, `forRecurringRule`); no new SQL. A deleted loan's rows are still returned.
  - `LoanHistorySource(audit, identity, names).read(id)` returns `LoanHistoryRead(entries, names)`; `LoanDetailReads` calls it in the same transaction as the rest of the detail. `LoanDetailLookups(history, names)` groups the two lookups so `LoanDetailReads` stays under detekt's LongParameterList.
  - `LoanDetailRead.history` defaults to null, so hand-built fixtures draw no History. `loanDetailBody(model, read, zone, working, actions)` takes the zone for the row times.
  - The words are grouped as `LoanHistoryTitles`, `LoanHistoryLabels`, `LoanHistoryTermLabels`, `LoanHistoryValues`, `LoanHistoryPhrases` (detekt again); `LoanValueRendering` renders a stored value ("none" for a missing side, "unknown" for an unreadable one).
  - Row rules: Created lists the facts ("EMIs already paid" only when non-zero; first EMI date and EMIs before tracking only here); Edited has a line per changed field; Closed and Reopened are read from a `closed_on` change; Deleted and Restored; an UPDATE that changes nothing visible is dropped; archive rows are ignored; newest first by `(at, id)`.
  - Confirm early and Skip write no loan audit row, so History stays unchanged (tested). A loan's history is its own rows only.
  - 3 new goldens `loan-detail-history-{light,dark,large-text-light}`; no existing golden changed. `LoanDetailFlowTest`'s ₹25,000.00 node counts were bumped because the Created row repeats the EMI.
  - **Forward notes.** F7a adds the loan link words to the transaction history; F6d needs nothing more.

### Step F7a — Loan actions on the transaction detail. Uses FD5, FD13, FD14
- **Red:**
  - `TransactionLoanFlowTest`: an expense's overflow offers Link to a loan and Converted to EMI; linking shows "EMI · Home loan" (tap → loan detail) and the loan's EMIs list gains it; Unlink removes both; Converted to EMI → pick a loan → the fact reads "Converted to EMI · iPhone EMI", Home's spent drops by the amount; New loan from this purchase → the form prefilled (lender, principal, first EMI a month on, pays from), save → the loan exists with the purchase converted; an income and a transfer offer none of these; a linked expense whose loan is deleted reads "deleted loan", not tappable, and still offers Unlink.
  - `TransactionHistoryMapperTest`: "Linked to loan Home loan", "Unlinked from loan", "Converted to EMI · iPhone EMI", "Conversion undone"; an unknown loan id reads "unknown".
- **Green:** `ui/transactions` detail fact, overflow actions and `ui/loans/LoanPickerSheet.kt`; the form's `convert=` prefill; `TransactionHistoryMapper` columns; `RecordNames.loans`; `EntityAction.LINK_LOAN`, `UNLINK_LOAN`, `CONVERT`.
- **Forward note from F3a (LoanLinked is reachable from the edit form):** once a link exists (F5b catch-up or this step), the edit form for a stored expense still offers Income in `typeOptions` (`TransactionEditRules.kt`), so Edit, Income, Save on a linked EMI or a converted purchase reaches `LoanLinked`, which `launchSave` shows as a retryable "Couldn't save" and logs as `entity_save_failed`. This step must drop INCOME from `typeOptions` for a linked or converted expense, or show "Unlink it from its loan first"; **its Red must cover it** (a `TransactionEditRulesTest` case and a flow case: edit a linked expense, no Income option, nothing logged).
- **Phases:** state and history mapper; detail, sheet and form prefill; goldens; docs.
- **As built (F7a):** status **built** (full `check` count: see PR).
  - **Edit rules.** `TransactionEditRules.typeOptions` offers only Expense for a stored expense that is linked (`loanId`) or converted (`neutralisedByLoanId`): the F3a forward note is closed by dropping Income, not by showing "Unlink it from its loan first" in the form.
  - **Header overflow.** The detail had no overflow, so F7a adds one (`DetailLoanMenu`, "More options"), drawn only when `loanActions` is non-empty and disabled while busy. It moved three existing goldens (`transaction-detail-expense-light`, `-itemised-dark`, `-unverified-light`; only the icon changed; owner reviewed the `_compare.png`).
  - **Deleted loan.** The fact reads "EMI · deleted loan" / "Converted to EMI · deleted loan" (the kind is still said), plain text and not tappable; Unlink is still offered. A loan with no name in history reads "unknown".
  - **Picker.** Names only (no "₹x a month": `LoanChoice` has an id and a name); open loans in core's order; Convert adds "New loan from this purchase" and still offers it with no open loans. `LoanPickerHost` keeps the picker in `rememberSaveable`, drops it when the transaction stops offering the action, and drops it at once on "New loan" so a back-stack restore does not reopen it.
  - **`Unlink` is not gated** by `loanActions` (core's unlink of an unlinked transaction writes nothing); Link and Convert are.
  - **Stale screens.** `LoanLinked`, `NotLinkable` and a loan gone are answers, not failures: a fixed message (`LedgerError.formMessageRes()`), nothing logged, the screen re-reads; a deleted transaction ends in not-found. **Move on a stale link (core, FD5):** linking an expense that is already an EMI of another loan moves the link in one UPDATE; only a converted purchase is refused. The menu offers Link to an unlinked expense only, so only a very stale screen reaches the move.
  - **`convert=` prefill.** `ConvertRequest` parses strictly (a lowercase 36-character UUID shape, then a live, unlinked, non-transfer expense with an existing account); a bad argument is ignored and the empty form opens. First EMI is `AnchoredDates.monthsFrom(purchase day in the clock's zone, 1)`; save is one `LoanScheduleService.create(convertedPurchase = ...)` transaction; a purchase linked or turned into income meanwhile rolls it back and `purchaseRefusal` says so.
  - **ViewModel.** `begin` merged into `perform(action, allowed, write)` (the ViewModel was at the function limit); the unused public `reload()` was removed; `buildHistoryTexts` is `internal`.
  - **Goldens.** 10 new (`transaction-detail-loan-{emi-light,converted-dark,deleted-light,emi-large-text-light,menu-light}`, `loan-picker-{link-light,convert-light,empty-light,convert-dark}`, `loan-edit-purchase-refusal-light`) and the 3 above re-recorded.
  - **Known cosmetic nits (recorded, not fixed).** The picker title and prompt start at about 20dp while the rows start at about 16dp (`PftBottomSheet` title padding vs `ListItem`); the Loan fact has no chevron or link colour, so a tappable and a non-tappable fact look alike; the form's refusal line sits at the end of the schedule section, possibly below the fold above Save; the menu golden is a bare crop of the popup; the new detail goldens' fixtures show "Added by unknown on unknown" and an empty History.
  - **Forward notes.** F7b adds the "Converted to EMI" chip on rows (the detail's fact is already in). F8 owns the Recurring text for `ManagedByLoan`.

### Step F7b — The "Converted to EMI" chip on rows. Uses FD6, FD13
- **Red:** `TransactionRowMapperTest`: a converted purchase gets the chip and keeps its amount; an EMI gets none; an unverified converted purchase keeps "Needs review" as the chip and says "Converted to EMI" in its meta line; TalkBack reads the state once. `TransactionsTabFlowTest`: the row shows the chip and the banner excludes it; Home Recent and search show the chip.
- **Green:** `TransactionRowMapper` (`:110` neighbour), `TransactionRowTexts`; re-record only the affected goldens.
- **Phases:** state; goldens; docs.
- **As built (F7b):** status **built** (full `check` count: see PR).
  - **Flag.** `TransactionRowModel.convertedToEmi`, set by `TransactionRowMapper.single()` from `neutralisedByLoanId != null` with no loan lookup, so a purchase whose loan was deleted is still marked; an EMI (`loanId`) gets no chip; a transfer is never flagged.
  - **One chip slot.** "Needs review" (warning) keeps it; otherwise "Converted to EMI" is a neutral `StatusChip`. A row that is both says "Converted to EMI" at the end of its meta line. TalkBack speaks the converted state once, after "Needs review", whether drawn as chip or in meta.
  - **Deviation.** The plan named `RowTexts`/`TransactionRowTexts`; not needed: the flag is a model field and the composable owns the words (string `transaction_converted_to_emi`).
  - **Meta wraps for that row.** The both-states meta line wraps (3 lines at 1x) instead of staying one line with an ellipsis, because the 1x golden showed the added words truncated away. Every other row's meta stays one line.
  - **Consumers for free.** Month list, Home Recent, search, loan detail (EMIs and "Converted purchase") and budget detail; the banner and day totals already excluded converted purchases (F3b) and include EMIs.
  - **Goldens.** 3 new (`transaction-row-converted-{light,dark,light-2x}`); `loan-detail-converted-light` re-recorded (its fixture now flags the Phone row, so it shows the chip; owner reviews the `_compare.png`).
  - **Tests.** Flow tests count the chip with `useUnmergedTree = true` (the row uses `clearAndSetSemantics`).
  - **Forward notes.** F8 (EMI rules in the Recurring screens) is next.

### Step F8 — EMI rules in the Recurring screens. Uses FD9, FD13
- **Red:** `RecurringFlowTest`: an EMI rule lists with the "EMI" badge; its detail has no Delete and its Edit opens the loan form; confirm and skip work as for any rule. `RecurringRowMapperTest`: badge per kind.
- **Green:** `RecurringRowMapper`, `RecurringDetailMapper`, `RecurringDetailActions`, `RecurringTexts`.
- **Phases:** one build phase; docs.

### Step F-final — Integrate
- `docs/features/loans-and-emis.md` checked against the emulator; "As built (F)" in M1a; root README status and schema v9; graph refreshed; then `feat/m1a-loans` → `main`.

### PR breakdown (incremental — required)

**Target branch.** Base feature branch **`feat/m1a-loans`**, cut from `main` at `91d137c` or later. Slice PRs target it from short branches `feat/m1a-loans-<slice>`; F-final merges it to `main`. F0 is a docs PR straight to `main`.

| PR | Scope (steps) | Target | Depends on | Tier (CLAUDE.md §8) | Why it's independently reviewable |
|----|---------------|--------|------------|---------------------|-----------------------------------|
| F0 | this plan and the pointers | `main` | — | T0 docs only | one document |
| F1 | loan entity, `LoanService`, `LoanProgress` | base | F0 | T2 entity pattern, pure calculator | one entity, core only |
| F2 | Room v9; link and loan fields on transactions and rules; `RuleKind.EMI`; `ManagedByLoan` | base | F1 | T3 schema, first `ALTER TABLE` on the FTS content table | one migration and the fields it carries |
| F3a | `LoanLinks`, edit guard, `linkedToLoan` (built) | base | F2 | T3 writes on transaction rows; `data/` | links only |
| F3b | converted purchases out of totals, spending, balances | base | F2 (parallel with F3a) | T3 money invariants (double count); `data/` | one exclusion rule in three reads |
| F4 | `LoanOverview` reads | base | F3a | T2 reads over fakes | reads only |
| F5a | `EmiRuleWriter`, `LoanScheduleService`, `rulesOfLoan` | base | F3a, F4 | T3 atomic loan + rule writes; `data/` | schedule lifecycle only |
| F5b | catch-up and confirm link EMIs | base | F5a | T3 unattended writes, never-silent invariant | one write point |
| F5c | the anchor day in the schedule and the date engine (Q12) | base | F5b | T2 pure date maths, oracle-checked | one pure concern; existing rules unchanged |
| F5d | `recurring_rule.anchor_day`, `EmiRuleWriter` sets it, Room v10 (Q12) | base | F5c | T3 schema, migration, `data/`, unattended dates | one column and its one writer |
| F6a | mockup (T0, first), Loans screen, More row | base | F5b | T2 screen | one screen |
| F6b | loan form, `DigitsText` promotion (built) | base | F6a, F5d | T2 form, untrusted input | one form |
| F6c | loan detail and its actions; a late EMI schedule starts after the EMIs already linked (Q13) (built) | base | F6b | T2 screen, plus a small core change (Q13) | one screen |
| F6d | loan history | base | F6c | T3 (T2 + `data/` bump) | one query + one mapper |
| F7a | transaction detail loan actions, picker, conversion prefill, history words | base | F6b, F3b | T2 screen, untrusted route args | one detail section |
| F7b | "Converted to EMI" chip | base | F3b, F6a | T2 shared row, goldens | one row change |
| F8 | EMI rules in the Recurring screens | base | F2 (ordered after F6c) | T1 follows the subscription badge | one badge and two actions |
| F-final | slice F → `main` | `main` | F1–F8 | T0 merge, docs | one capability |

Eighteen PRs (F5c and F5d added 2026-12-17), one session each (CLAUDE.md §8). F3a and F3b can run in parallel; F7b and F8 can run in parallel with F6c..F7a; everything else is sequential.

**Build phases** (`/orchestrate-pr` step 2: a fresh developer per phase, then docs on Sonnet `medium`):
- **One build phase, then docs:** F1, F3a, F3b, F4, F5a, F5b, F8.
- **F2:** (1) core fields, init checks, `RuleKind.EMI` with the app `when` branches and `ManagedByLoan`; (2) Room entities, DAOs, `MIGRATION_8_9` from the exported `9.json`, `migrate8To9`, mappers, repository, wiring; then docs (ER diagram regenerated with `python3 tools/erdiagram/erdiagram.py`).
- **F6a..F7b:** the phases listed in each step; F6a's mockup is its own session step.
- **F0, F-final:** T0, no developer.

## 7. Test plan

**Unit (core, Kotest, ≥ 90% on `:core:ledger`, `:core:recurring`, `:core:budget`):** loan model and draft (ranges, fail closed, complete audit fields); `LoanService` lifecycle; `LoanProgress` (named cases, exact sums, a property); `LoanLinks` (every rule, every refusal writes nothing, amount and lines untouched); the `TransactionService.edit` guard; `Totals` and `InMemorySpendingQueries` exclusion; `LoanOverview`; `EmiRuleWriter` (start after the paid EMIs, count, category, refusals, sync); `LoanScheduleService` (atomic create, close/reopen, delete/restore, conversion); catch-up and confirm linking (AUTO, CONFIRM, blocked, idempotent).

**Integration (app, Robolectric, real in-memory Room):** `migrate8To9`; repositories and mappers (fail closed); `linkedToLoan` with budget ids; the spending, totals, balance and budget exclusions over Room (uncapped); catch-up EMIs over Room (concurrent, linked); `forLoan`; flow tests for the Loans screen, form, detail, history, transaction detail actions, the chip and the EMI badge. **Instrumented on `pft35`:** encrypted migration 1 → 9.

**Edge and failure cases:** EMIs already paid equal to the tenure; a 31st first EMI date; no tenure; rate 0; a schedule start over a year back; a deleted loan with linked EMIs and a converted purchase; a closed loan linked late; type change of a linked expense; a transfer or income offered a link; an itemised converted purchase; restore of a deleted EMI.

**Acceptance criteria → tests**

| AC | Test |
|---|---|
| LN-1 EMI is an expense, Loan EMI by default, counted, linked | `EmiRuleWriterTest` (category), `RecurringCatchUpEmiTest`, `LoanLinksTest`, `RoomSpendingQueriesTest` (EMI present), `TransactionLoanFlowTest` |
| LN-2 one loan with lender, fragment, EMI, start, principal, rate, tenure | `LoanDraftTest`, `LoanServiceTest`, `LoanEditFlowTest` |
| LN-3 paid derived from linked EMIs | `LoanProgressTest`, `LoanOverviewTest` (deleted EMI drops out), `LoanDetailFlowTest` |
| LN-4 schedule feeds recurring; upcoming ahead | `EmiRuleWriterTest`, `LoanScheduleServiceTest`, `RecurringCatchUpEmiTest`, `LoanEditFlowTest` (Needs you), `RecurringFlowTest` (EMI badge) |
| LN-5 converted purchase neutralised, audited, nothing twice | `LoanLinksTest`, `TotalsTest`, `RoomSpendingQueriesTest`, `RoomBudgetIntegrationTest`, `AccountBalanceIntegrationTest`, `TransactionLoanFlowTest`, `TransactionHistoryMapperTest` |
| L-6 / X-1 generated EMIs unverified, source recurring | `RecurringCatchUpEmiTest` |
| INT-2 / L-8 audited, attributed | `shouldHaveAudited` in every service test; `LoanHistoryMapperTest`; `RoomAuditColumnsTest` |
| INT-6 derived totals only | `LoanProgressTest` (nothing stored), the exclusion tests (computed per read) |
| CLAUDE.md §3.7 no content in logs | `LogEventShapeTest`, `LoggingScanTest` |

## 8. Security considerations

- **Untrusted input:** form text (lender, name), amounts (`PaiseParser`), the rate (`PaiseParser` grammar → basis points, range-checked), tenure and EMIs already paid (`DigitsText`, ASCII only), the fragment (`requireMaskedIdentifier`); all validated again in core. Route arguments (`id`, `convert`) are parsed strictly; an unknown or deleted id pops with a fixed notice, and `convert` is checked as a live unlinked expense by `markConverted` itself.
- **Fail closed:** mappers refuse inconsistent rows without echoing values; `init` blocks refuse inconsistent models; a refused write leaves no row and no audit; a missing Loan EMI category is an `IllegalStateException`, never a guess; an EMI that cannot be linked rolls its date back.
- **Invariants (CLAUDE.md §3.8):** generated EMIs are UNVERIFIED and source `recurring`; nothing is skipped or closed without a user action; a conversion never deletes or alters the purchase, it is reversible and audited; the sum invariant stays with `TransactionService` (`LoanLinks` changes only the two link fields).
- **Privacy:** the fragment, lender, names and amounts never reach a log or an error message; `LogEvent`s are enums and counts.
- **Queries:** Room DAOs with bound arguments; the spending fragment is a constant chosen by an internal flag.
- **Android surface:** no new permission, component, dependency or network; screens inherit `FLAG_SECURE`.
- **Per PR:** F2 migration from exported JSON and encrypted migration on `pft35`; F3a no `ui/` caller of `LoanService` lifecycle; F3b exclusion applied in all three reads and nowhere else; F5b never catches `CancellationException`; F6b..F7a no exception text shown or logged.

## 9. Documentation updates (all required surfaces)

| Surface | What | Step |
|---|---|---|
| Inline KDoc | every public class and function in `loan/` and `recurring/loan/`; `LedgerTransaction` (writers, link fields, init); `SpendingQueries`, `Totals`, `directionTotals` (FD6); `RuleKind.EMI`; `RecurringService` EMI refusals; `RecurringCatchUp` linking; Room entities, DAOs, mappers; new composables | each |
| `core/ledger/README.md` | `loan/` (model, service, links, progress, overview), `LoanLimits` under Configuration, the converted-purchase rule, `linkedToLoan`, `forLoan`, `RecordNames.loan`, the new errors | F1, F3a, F3b, F4, F6d, F7a |
| `core/recurring/README.md` | the EMI kind and its refusals, `EmiRuleWriter`, `LoanScheduleService`, linking in catch-up | F2, F5a, F5b |
| `app/README.md` | `data/loan`, v9, `ui/loans`, `ui/common/DigitsText`, More row, loan routes under `MAIN`, transaction detail loan actions | F2, F6a–F8 |
| `docs/features/loans-and-emis.md` (new) | what a loan is, the fields, EMIs paid before tracking, the schedule (ask first or automatic, how it starts), linking and unlinking EMIs, card EMI conversion and what it excludes (spending, budgets, balance) and what it does not (the list, search), progress and its limits (no amortisation, an itemised EMI counts whole), close/reopen, delete/undo | F6a–F7b |
| `docs/features/transactions.md` | the Loan fact and actions, the "Converted to EMI" chip, totals excluding converted purchases | F7a, F7b |
| `docs/features/budgets.md` | converted purchases are not counted; EMIs are | F3b |
| `docs/features/recurring.md` | EMI rules: badge, managed from the loan | F8 |
| `docs/features/accounts.md` | a converted purchase is not in the balance | F3b |
| `docs/architecture/data-model.md` | v9 table and columns, the link invariant, why `ALTER TABLE`; regenerate the ER diagram (`python3 tools/erdiagram/erdiagram.py`; the `erdiagram-fresh` push hook fails otherwise) | F2 |
| `docs/architecture/code-structure.md` | `ledger/loan/`, `recurring/loan/`, `app/data/loan/`, `app/ui/loans/`, `ui/common/DigitsText` | F1, F2, F5a, F6a, F6b |
| `docs/architecture/overview.md` | the loan flow across ledger and recurring; `LoanScheduleService` as the app's entry | F5a |
| `docs/plans/2026-10-28-m1a-core-ledger.md` | pointers (F0); "As built (F)" (F-final) | F0, F-final |
| `docs/plans/2026-11-18-m1a-slice-c-transactions.md` | note on `:45` | F0 |
| `docs/learnings/README.md` + the matching `docs/learnings/digest/` part | one entry per PR; digest lines for standing rules (the first `ALTER TABLE`, the converted-purchase rule in three reads, links written only by `LoanLinks`) | each |
| Root `README.md` | status, schema v9 | F-final |

## 10. Risks & mitigations

| Risk | Impact | Mitigation |
|---|---|---|
| Room's validation refuses a foreign key added by `ALTER TABLE` | F2 blocked | `migrate8To9` runs Room's validation; fallback is no `ForeignKey` on the two transaction columns with core enforcing the loan (§4), never a rebuild of the FTS content table |
| A converted purchase is still counted somewhere | double count, LN-5 broken | one rule in three named reads, each with KDoc pointing at the others; tests on totals, AUTO and MANUAL budgets and balances; M3 statistics must read through `SpendingQueries` (digest line) |
| A spend read forgets the rule later | silent double count | the digest rule "spend is read only through `SpendingQueries`" already holds; F3b adds the converted rule to it |
| An EMI is generated twice or half-linked | wrong paid amount | the link is written in the date's transaction; E's deterministic ids, UNIQUE index and single-flight trigger; concurrent test over Room |
| `LoanLinks` writing transaction rows erodes the "one writer" rule | a later change slips past the sum check | it copies only the two link fields; a test reads amount and lines back after every link; KDoc on `LedgerTransaction` names it |
| The app calls `LoanService.close/delete` directly | a running schedule for a closed or deleted loan | KDoc; reviewer checks no `ui/` caller; catch-up fails closed on a deleted loan |
| Card statements in M1b carry a reversal credit for the conversion | the purchase reversed twice | forward note for M1b: the matcher links a conversion credit to its loan instead of logging an income |
| Restoring a loan restores its schedule's gap | a backlog of waiting or unverified EMIs | visible in Needs you (E's rule); the feature doc says so |
| `TooManyFunctions` / `LongParameterList` mid-PR | stalled F3a, F5a, F6b | `LoanLinks`, `EmiRuleWriter`, `LoanScheduleService` and the form's `onChange` entry decided up front (§2.2) |
| G1 starts before F-final | two v9 migrations | G1 is cut after F-final (§4) |

## 11. Rollout & verification

1. After each PR: `check --no-build-cache` green through `runner.py start`, coverage ≥ 90% on `:core:ledger`, `:core:recurring`, `:core:budget`.
2. After F2: `migrate8To9` on the JVM; `EncryptedMigrationTest` + `EncryptedDatabaseTest` on `pft35` against a v8 database holding real-shaped (redacted) data; the pre-migration backup is written; search still finds an old transaction.
3. After F6c..F8 on `pft35` (debug build), emulator date 14 Dec 2026 (`adb root` first), driven with `tools/agent/ui.sh list` / `ui.sh tap <text>`:
   - create "HDFC Bank · Home loan, ₹25,000, first EMI 5 Jan 2023, 240 months, 36 already paid, pays from HDFC Savings, ask me first": Needs you shows Jan..Dec 2026 EMIs waiting; confirm 5 Jan; the loan detail reads 37 of 240 and the EMI appears under EMIs and in Transactions with category Loan EMI;
   - type a ₹60,000 purchase on the HDFC card, then Converted to EMI → New loan from this purchase, 6 months, rate 0, add automatically: Home's spent and the card balance drop by ₹60,000, the row shows the chip, an Electronics budget no longer counts it;
   - move the date to 15 Jan 2027 and reopen the app: one unverified ₹10,000 EMI on the card, linked; reopen again: no second one;
   - Undo the conversion from the purchase's detail: spent and balance rise again;
   - close the home loan: its rule is cancelled; reopen it next month: the closed dates show Skipped in its rule detail;
   - delete the card EMI loan, Undo: the loan and its schedule return.
4. F-final: the feature doc matches the emulator; graph refreshed.
5. **Rollback:** each PR reverts on the base; after F-final, reverting leaves v9 columns unused (Room never downgrades), so a forward fix is preferred. Links are plain columns; with the code reverted, a converted purchase would count again (documented).

## 12. Open questions

**Answered 2026-12-14: the owner accepted every default (Q1..Q11 all Yes).** The "Default" column below is therefore the decision.

| # | Question | Default |
|---|---|---|
| Q1 | Keep the EMI and conversion links as two columns on the transaction (`loan_id`, `neutralised_by_loan_id`, as the M1a plan says), written only by a small `LoanLinks` service, rather than a separate link table? | **Yes** (FD4) |
| Q2 | Does a purchase converted to EMI also leave the **account balance** (the card issuer reverses it and bills EMIs), as well as spending totals and budgets? It stays in the list and search with a "Converted to EMI" chip either way | **Yes**, all three |
| Q3 | Record "EMIs already paid before tracking" on a loan (an opening checkpoint, like an account's opening balance), count it in progress, and start the schedule at the first EMI not yet paid? | **Yes** |
| Q4 | Are a loan's first EMI date and EMIs already paid fixed after creation (to change them, delete and re-create)? | **Yes**; everything else stays editable |
| Q5 | Is an EMI schedule edited and deleted only through its loan (the Recurring screens show it with an "EMI" badge and can confirm, skip, pause and resume it, but Edit opens the loan and there is no Delete)? | **Yes** |
| Q6 | Link EMIs and conversions from the **transaction detail** only in slice F: no Loan chip in the add form and none in the transaction filter (recorded as roadmap R-17 in the PRD; R-6 is the release review)? | **Yes** |
| Q7 | Deleting a loan deletes its schedule but leaves its EMIs as ordinary linked expenses (shown "deleted loan") and its converted purchase still out of spending; Undo restores both? | **Yes** |
| Q8 | Closing a loan cancels its schedule; reopening resumes it with the closed months recorded as skipped; a loan whose EMIs are all paid shows "All paid · Close loan" and never closes by itself? | **Yes** |
| Q9 | An HTML mockup of the screens for your review before F6a? | **Yes** |
| Q10 | Loan fields: lender required, name optional (the title is the name, else the lender); the loan-account fragment exactly four digits as for accounts; the rate as a percentage with up to two decimals, 0 allowed (no-cost EMI); tenure 1–600 months? | **Yes** |
| Q11 | Default "When due" for a new EMI schedule: "Ask me first" (as for recurring rules)? | **Yes** |
| Q12 | Month-end EMI day: a rule's dates anchor on its start date, so a first EMI on 31 Oct 2025 with 4 paid starts 28 Feb 2026 and stays on the 28th, while `LoanProgress.lastEmiDate` says 31 Aug 2027. Add the anchor day to `recurring_rule` in a later migration? | **Answered 2026-12-17: Yes, fix before F6b.** Built as F5c (engine) and F5d (rule, Room v10); see [`2026-12-17-m1a-slice-f-emi-anchor-day.md`](2026-12-17-m1a-slice-f-emi-anchor-day.md) |
| Q13 | A schedule added to a loan that already has EMIs (the F5a forward note: three manual EMIs, then `addSchedule`): start the rule after the latest EMI's date, or after the **count** of EMIs already there? | **Answered 2026-12-18 (owner): by count.** `paid = emisBeforeTracking + live EMIs linked to the loan`; the rule starts `monthsFrom(firstEmiDate, paid)` with `tenure - paid` EMIs; all paid is refused. Built in F6c (core `emiRecurrence`, `LoanLinks.emiCount`); an EMI paid a few days early or late must not shift the next date |
