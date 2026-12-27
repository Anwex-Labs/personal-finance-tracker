# Plan: M1a slice G — Goals (reviewed and consolidated)

| Field       | Value |
|-------------|-------|
| Date        | 2026-12-22 |
| Author      | architect |
| Status      | Approved: the owner accepted every §12 default (Q1..Q9) on 2026-12-22; recorded in G0 |
| Related ACs | PRD G-1 (name, target, optional date, progress derived from linked contributions), G-2 (transactions linked as contributions); G-3 stays M2; L-6/B-3 (unverified shown apart), L-8/INT-2 (attributed, audited), INT-3 (tombstones), INT-6 (derived totals only); CLAUDE.md §3.8 (nothing silently dropped, merged or altered) |
| Plan owner  | akashg (repo owner) |

**Foundation.** Slice F is merged to `main` (PR #160, `28880f0`), so the schema is at v10 (`app/src/main/kotlin/dev/imagh/pft/app/data/PftDatabase.kt:97`) and slice G's change is **v10 → v11** (`MIGRATION_10_11`, the exported `11.json`; M1a plan `:431`). Cut `feat/m1a-goals` from that `main`. Every `file:line` below was taken at `28880f0`.

**Why this plan exists.** Slice G is specified only in outline: the M1a plan's G1/G2 (`2026-10-28-m1a-core-ledger.md:428-436`), its §4 row v11 (`:178`), its PR row (`:490`), the itemised amendment ("an itemised transaction linked to a goal counts its amount once", `:434`) and the design-system rows "G2 uses `ProgressMeter`; completion uses the `bouncy` spring, which reduced motion skips" (M1a `:154`, design plan `:256`, `:812`). This plan reviews them against the code after slices C to F and is the **one** document an agent is briefed from, by section. Where they conflict, this plan wins; §2.2 lists every change. Decisions are **GD1..GD15** (never confused with step ids G1..G6b or PRD G-n).

---

## 1. Requirement

**Need.** The household saves towards a few things at once: an emergency fund, a trip, a down payment. Today the money moves (a transfer to a savings account, an RD or SIP debit, a gift) but nothing says which goal it was for or how far each goal has got, so the owner keeps that in their head or in Cashew. Slice G makes a goal a first-class record and lets any transaction count towards one, with progress always derived from the linked transactions (PRD G-1, G-2, INT-6).

**Done means:**
1. **Goal (G-1).** The user creates a goal with a name, a target amount, an optional target date and an optional amount already saved before tracking. Goals are edited, archived, unarchived, deleted and restored; every change is audited.
2. **Contributions (G-2).** From a transaction's detail the user adds it to a goal, moves it to another goal or removes it. An income, an expense or a transfer can be a contribution; a transfer counts **once** (its link is stored on the incoming leg). Each change is one audited update of the transaction.
3. **Progress (INT-6).** A goal shows the amount saved (already saved + Σ linked live contributions), the share of the target (basis points, capped at 100%), what is left, "Reached" when saved ≥ target, and, with a target date still ahead, the amount needed a month. Unverified contributions are drawn apart (hatched), as budgets do (B-3). Nothing is stored.
4. **Screens.** A Goals screen (from More), a goal form, a goal detail (progress, contributions, history), the "Goal" fact and the add/remove actions on the transaction detail, and goal words in a transaction's history.
5. **Gates.** `./gradlew check` is green with ≥ 90% coverage on `:core:ledger` and `:core:budget`. The v10 → v11 migration passes on the JVM and on the encrypted file on `pft35`. Nothing logs an amount, a name or a date.

**Out of scope.**
- **M2:** splitting a transaction across goals or sharing a goal between users (G-3, B-5).
- **Not built in G (each a §12 question or a later roadmap item):** withdrawals that reduce a goal (Q1); a goal field in the transaction add form or the transaction filter (Q3, roadmap R-17); a Home card for goals; linking a recurring rule so its generated transactions join a goal automatically; goal notifications (M1b); goals in the Cashew import (slice I); statistics (roadmap R-5); interest or returns on the saved amount.

## 2. Current state

### 2.1 What G plugs into (reuse as is)

**Core ledger** (`core/ledger/src/main/kotlin/dev/imagh/pft/ledger/`)
- `LedgerTransaction` (`transaction/LedgerTransaction.kt:57-81`): `loanId` and `neutralisedByLoanId` are the last fields, defaulted, with an `init` that fails closed; `auditFields()` lists them flat (`:106-107`). The KDoc names the writers of each field (`:16-24`).
- `TransactionService.edit` builds the new row with `old.copy(...)` (`transaction/TransactionService.kt:151`), so a field it does not name is kept; it refuses only an income edit of a loan-linked expense (`:145`). `TransferService.editLeg` also uses `old.copy` (`transaction/TransferService.kt:200`), so both legs keep any link through an edit; delete and restore act on both legs.
- `LoanLinks` (`loan/LoanLinks.kt:46-123`): the pattern for a link writer, one audited `AuditedWriter.update` per call that changes only the link field; `markConverted` (`:83-91`) is where a goal-linked purchase must be refused (GD5).
- `LoanOverview` (`loan/LoanOverview.kt`) and `LoanProgress`: the read and pure-progress pattern (one `runner.inTransaction` per read; order by `Validation.nameKey` then id; `NEWEST_FIRST`).
- `TransactionRepository.linkedToLoan` (`transaction/TransactionRepository.kt:32`): the "live transactions tied to X, with budget ids" read G copies for goals.
- `AuditedWriter.archive` / `unarchive` (`audit/AuditedWriter.kt:138`, `:158`); `Validation.requireName`, `requireAmount`, `requireLive` (refuses deleted **and** archived), `requireNotDeleted`, `nameKey` (`validation/Validation.kt:22-106`).
- `RecordNames(accounts, categories, tags, loans)` (`query/RecordNames.kt`, four parameters, `loan(id)`); `AuditQueries.forLoan` (`audit/AuditQueries.kt:47`) over the generic `(entity_type, entity_id)` DAO query.
- `LedgerError` (`validation/LedgerError.kt`): `DuplicateName(what)` (`:96`), `Archived`, `LoanLinked` ("Unlink it from its loan first", `:176`). Typed ids end with `OccurrenceId` (`ids/Ids.kt:141`).
- Test fixtures: `LedgerTestKit`, `InMemoryEntityRepository` (runs `AuditFieldsCheck`), `InMemoryTransactionRepository`, `InMemoryLoanRepository`, `shouldHaveAudited`, `TestClock`.

**Core budget.** `BudgetService` refuses a duplicate live name through a private `requireNameFree(live, name, except)` (`core/budget/src/main/kotlin/dev/imagh/pft/budget/BudgetService.kt:262-272`), on create, edit and restore (`:87`, `:121`, `:162`). Goals need the same rule (GD3), so it is promoted, not copied.

**App** (`app/src/main/kotlin/dev/imagh/pft/app/`)
- Room: `PftDatabase.VERSION = 10`; `Migrations.MIGRATION_9_10` (`data/Migrations.kt:482`) and `ALL` (`:490`); `MIGRATION_8_9` is the `ALTER TABLE ... ADD COLUMN ... REFERENCES` pattern for `ledger_transaction` (`:439-447`). `LedgerTransactionEntity` declares the loan foreign keys and indexes on the entity (`data/transaction/LedgerTransactionEntity.kt:37-55`).
- `RoomTransactionRepository` has **ten functions** (`data/transaction/RoomTransactionRepository.kt:36-88`, privates included): detekt's `TooManyFunctions` reports at eleven, so a `linkedToGoal` needs one function moved out first (GD7). `TransactionDao.linkedToLoan` + `budgetLinksLinkedToLoan` (`data/transaction/TransactionDao.kt:47-67`) are the two queries to mirror.
- Transaction detail: `TransactionDetail.loanActions` (`ui/transactions/DetailStore.kt:49-57`); `DetailStore` is at **six constructor parameters** (`:146-153`, detekt's `LongParameterList` limit); `TransactionDetailViewModel` has **ten functions** (`ui/transactions/TransactionDetailViewModel.kt:112-241`); `DetailLoanMenu` takes five required parameters (`ui/transactions/DetailLoanControls.kt:36-42`). Adding goal actions to each as they stand breaks detekt, so G6a reshapes them first (GD11).
- History: `TransactionHistoryMapper` names the loan keys (`ui/transactions/TransactionHistoryMapper.kt:39-43`) and words them in `loanLines` (`:285-291`); `HistoryNames`/`HistoryRefs` carry `loans` (`ui/common/HistoryRows.kt:40`, `:61`, `:83`).
- UI blocks: `EntityListScreen` (active rows plus a collapsed "Archived (n)" section), `EntityRow` (`progress`, `badge`), `ProgressMeter` / `ProgressMeterModel(verifiedBps, unverifiedBps, …)` (`ui/common/ProgressMeterModel.kt:33`), `StatusChip`, `MoneyText`, `EditFormScaffold`, `launchSave`, `NameField`, `AmountField`, `DateField`, `CollapsingHeaderScaffold(Dashboard)`, `FactsSection`, `BottomActionBar`, `UndoDeleteSnackbar`, `AuditHistoryList`, `HistoryRows.kt`, `PftBottomSheet`, `TransactionRowMapper.toModel(entry, …)` (used by the loan detail, `ui/loans/LoanDetailBody.kt:155`), `PftMotion.bouncy` (`ui/theme/PftMotion.kt:98`), `PftSymbol.SAVINGS` (`ui/theme/PftSymbol.kt:131`).
- More: the Loans row (`ui/more/MoreScreen.kt:79-86`); `Routes` is at detekt's limit, so loan routes are top-level functions (`ui/nav/LoanRoutes.kt`, slice F "As built (F6c)").
- `LogEvent.EntityKind` ends with `LOAN`; `EntityAction` has `ARCHIVE`, `UNARCHIVE`, `DELETE`, `RESTORE`, `LINK_LOAN`, `UNLINK_LOAN`, `CONVERT` (`log/LogEvent.kt:125-210`).
- `AppServices` builds the graph (`di/AppServices.kt`; loans `:111-162`, `recordNames` `:243`).

### 2.2 Review findings: what changes against the earlier plans

| # | Earlier text | Finding against the code | This plan |
|---|---|---|---|
| 1 | M1a §4 v11: `goal`: name, target_amount, target_date, archived | a fund that already holds ₹40,000 would read "₹0 saved"; loans needed the same opening checkpoint (`emis_before_tracking`, F Q3) | add `saved_before_tracking` (paise, ≥ 0, default 0, editable) (GD2, §12 Q2) |
| 2 | M1a G1: `linkContribution` on `GoalService` | a service with lifecycle plus links passes ten functions; F split `LoanLinks` out for the same reason | links are their own class **`GoalLinks`** (GD4) |
| 3 | M1a G1: "for a transfer, only the IN leg carries the link" | kept; the detail shows a transfer as one entry opened from either leg (`DetailStore.kt:184-188`) | `GoalLinks` takes either leg's id and writes the IN leg; `LedgerTransaction.init` refuses a goal on an OUT leg (GD4) |
| 4 | M1a G1: "progress = Σ linked live amounts" | a converted purchase is left out of every ledger sum (digest `data-and-core.md`, "a new ledger sum must apply the same rule") | a converted purchase can never be a contribution: refused at both link points and by `init` (GD5), so the sum needs no exclusion |
| 5 | M1a G1: one Room step with core | a core field with an audited key and its column land in one PR (`RoomAuditColumnsTest`, digest) | `Goal` and `GoalService` first (G1, core only); `LedgerTransaction.goalId` lands with v11 (G2) |
| 6 | M1a G2: one UI PR | several sessions' work, and the detail screen is at three detekt limits (§2.1) | G5a..G6b, with a behaviour-preserving reshape first (G6a) |
| 7 | design plan: goals live under More | matches Loans | More → "Goals" under "Loans" (GD12) |

## 3. Design & decision

**GD1 — Where things live.** No new module (M1a §3.1: goals stay in the ledger). `:core:ledger` gains package `goal/` (`Goal`, `GoalDraft`, `GoalEdit`, `GoalRepository`, `GoalService`, `GoalLinks`, `GoalProgress`, `GoalOverview`, `GoalLists`, `GoalSummary`, `GoalDetail`, `GoalLimits`) and `GoalId` in `ids/Ids.kt`. `:core:recurring` and `:core:budget` are untouched apart from the GD3 promotion. Direction is unchanged: `money ← ledger ← {budget, recurring}`, `app → all`.

**GD2 — The goal.** `Goal(meta, name, targetAmount, targetDate, savedBeforeTracking) : LedgerEntity`.
- `name`: required, trimmed, ≤ `LedgerLimits.MAX_NAME_LENGTH`; unique among non-deleted goals by `Validation.nameKey` (archived ones included), checked on create, edit and restore (§12 Q5).
- `targetAmount`: `requireAmount` (1..`MAX_AMOUNT`).
- `targetDate`: optional, years 1..9999. A date in the past is allowed (the detail says "Target date passed"); it is never a refusal.
- `savedBeforeTracking`: paise, `0..MAX_AMOUNT`, default 0, **editable** (it drives no schedule, unlike a loan's EMIs paid). It may exceed the target (the goal is then reached).
- `archivedAt` (from `EntityMeta`) is the archive state; there is no status column.
- `auditFields()`: `name`, `target_amount`, `target_date`, `saved_before_tracking`.
- `init` fails closed (fixed message, no content) on a non-positive or too-large target or a negative or too-large saved-before amount.
- `GoalDraft.validated()` (pure) and `GoalEdit` (every field).

**GD3 — `GoalService(runner, writer, goals: GoalRepository, ids)`**: `create(draft)`, `edit(id, edit)`, `archive(id)`, `unarchive(id)`, `delete(id)`, `restore(id)`, `get(id)`. Seven functions; the runner is needed because the name check and the write share one transaction (as `BudgetService`). Every write audited; a refusal writes no row and no audit. Linked transactions are never touched by any of these (a deleted goal's contributions keep their link; §12 Q7).
- **Promotion (CLAUDE.md §3.4):** budgets' private `requireNameFree` moves to `:core:ledger` as `Validation.requireNameFree(live: List<T>, name, except: Id?, what: String, nameOf: (T) -> String)`; `BudgetService` calls it; the budget tests stay unchanged and green (the proof the move kept behaviour).

**GD4 — The link is one column, `ledger_transaction.goal_id`**, written only by **`GoalLinks(runner, writer, transactions: TransactionRepository, goals: GoalRepository)`** (concrete, four parameters; the runner makes "find the incoming leg, then write it" one snapshot).
- `LedgerTransaction.goalId: GoalId? = null` (last field), audited as `goal_id`. New `init` rules (fail closed, fixed messages): a goal on a `TRANSFER` row requires `direction == IN`; `goalId` and `neutralisedByLoanId` are never both set (GD5). Loan EMIs **may** be contributions (a "clear the car loan early" goal), so `goalId` and `loanId` may both be set.
- `link(transactionId, goalId)`: for an expense or income, one audited UPDATE of that row; for a transfer leg (either id), the group's **live IN leg** is found through `legsOfGroup` and updated, so a transfer counts once. Same goal again: no-op (nothing written). Another goal: moved (one UPDATE). One goal per transaction (splitting is G-3, M2).
- `unlink(transactionId)`: clears the link (for a transfer, the IN leg's); an unlinked one is a no-op; works when the goal is deleted.
- **Rules** (checked before anything is written; a refusal writes no row and no audit): the transaction is live (`NotFound`/`Deleted`); a converted purchase is `LoanLinked` ("Unlink it from its loan first"); the goal is live and not archived (`NotFound`/`Deleted`/`Archived` with `what = "goal"`).
- **Why a column, not a link table:** as FD4 of slice F: a column reaches every read through the one mapper with no join a path could forget; the M1a §4 row already names it.
- `LedgerTransaction`'s KDoc: `GoalLinks` writes only `goal_id`, never the payment facts or lines, so the sum invariant is not in play; `TransactionService` and `TransferService` keep it through edits (they copy).

**GD5 — A converted purchase is never a contribution (§12 Q4).** It has left every ledger sum (the card issuer reversed it), so counting it towards a goal would break the slice F rule. Enforced in three places that cannot disagree: `GoalLinks.link` refuses it (`LoanLinked`); `LoanLinks.markConverted` refuses a goal-linked expense with the new `LedgerError.GoalLinked` ("Remove it from its goal first", one check before the copy, `loan/LoanLinks.kt:87-90`); `LedgerTransaction.init` refuses both set, so the Room mapper inherits it. `GoalProgress` therefore needs no exclusion of its own; its KDoc says why. Expense contributions stay in spending and budgets (a SIP debit is still money out); the feature doc says so.

**GD6 — Progress (pure, `GoalProgress.of(goal, contributions: List<LedgerTransaction>, today: LocalDate)`).** `contributions` are the live transactions with `goalId == goal.id` (GD5 makes a converted one impossible).
- `savedVerified = savedBeforeTracking + Σ amount of VERIFIED`; `savedUnverified = Σ amount of UNVERIFIED`; `saved = savedVerified + savedUnverified`; all `Math.addExact` (an overflow throws, never wraps).
- `left = max(0, target − saved)`; `reached = saved ≥ target`.
- `verifiedBps`, `unverifiedBps`: share of the target, each capped by integer division before multiplying (`if (x >= target) 10_000 else x * 10_000 / target`, digest "overflow-prone percentages"), and `verifiedBps + unverifiedBps ≤ 10_000`; property-tested against `BigInteger`.
- With a `targetDate` on or after `today` and not reached: `monthsLeft = AnchoredDates.monthsBetween(today, targetDate) + 1` (this month counts), `perMonth = ceil(left / monthsLeft)` in paise (exact integer ceiling). Otherwise null; `targetPassed = targetDate != null && targetDate < today && !reached` (§12 Q6).
- An itemised contribution counts its whole amount once (M1a `:434`). Nothing is stored (INT-6).

**GD7 — Reads.** `TransactionRepository.linkedToGoal(goalId): List<LedgerTransaction>` (live rows with that `goal_id`, budget ids filled). Room: two `TransactionDao` queries mirroring the loan pair (rows, and `budget_transaction` rows by a plain `JOIN` on the same bound predicate, never `IN (:ids)`) in one `runner.inTransaction`. **Before** adding it, `RoomTransactionRepository.toModels` (a pure function) moves to `LedgerTransactionMapper.toModels(rows, links)`, so the class stays at ten functions.
`GoalOverview(runner, goals, transactions)` (one `runner.inTransaction` each, nothing written):
- `lists(today): GoalLists(active, archived)`, each `GoalSummary(goal, progress)`, by `nameKey` then id. `GoalRepository.allLive()` (archived included, deleted not).
- `detail(id, today): GoalDetail(goal, progress, contributions, contributionCount)`: newest first (`occurredAt` desc, id asc), the newest `GoalLimits.DETAIL_ROWS` (24); progress over **all** of them before the cut. Null for an unknown or deleted goal (an archived goal has a detail).

**GD8 — History.** `AuditQueries.forGoal(id)` over the existing generic DAO query (no new SQL). `ui/goals/GoalHistoryMapper` on `HistoryRows.kt`: "Created" (target, date when set, already saved when non-zero), "Name A → B", "Target ₹1,00,000 → ₹1,50,000", "Target date … → …" / "removed", "Already saved …", "Archived"/"Unarchived", "Deleted"/"Restored"; an unreadable value "unknown". Links show in each **transaction's** history: `TransactionHistoryMapper` gains `goal_id` ("Added to goal Emergency fund", "Removed from goal"); a transfer's history already merges the IN leg's own rows (`DetailStore.kt:101-117`). `RecordNames` gains `goals` (fifth parameter) and `goal(id)`; `HistoryNames`/`HistoryRefs` gain `goals`.

**GD9 — Configuration (CLAUDE.md §3.5).** Static: `GoalLimits.DETAIL_ROWS = 24` (ledger README). Per-goal values are DB data, audited. No new setting.

**GD10 — Errors and logs.** New `LedgerError.GoalLinked` (G3), mapped in `LedgerErrorMapping.kt` in the same PR (form-level, `null`; its string arrives with G6b, the first screen that can show it, as F did). `LogEvent.EntityKind.GOAL` (G5a or G5b, the first emitter); `EntityAction.LINK_GOAL`, `UNLINK_GOAL` (G6b); samples in `LogEventShapeTest`.

**GD11 — The transaction detail's link plumbing (G6a, behaviour-preserving, before G6b).**
- `TransactionDetailViewModel`: `linkToLoan`, `convertToEmi` and `unlinkFromLoan` become `link(target: DetailLink)` and `unlink(kind: LinkKind)`, where `DetailLink` is a sealed interface (`Loan(pick: LoanPick, id: String)`; G6b adds `Goal(id: String)`) and `LinkKind` an enum (`LOAN`; G6b adds `GOAL`). The class goes from ten to nine functions and stays there after goals.
- `DetailStore`: `DetailLoans` becomes one field of `DetailLinks(loans: DetailLoans)` (G6b adds `goals: DetailGoals`), so the constructor stays at six.
- `DetailLoanMenu` becomes `DetailLinkMenu(offered: List<EntityAction>, enabled: Boolean, onAction: (EntityAction) -> Unit)`.
- Proof: every F7a test (`TransactionLoanFlowTest`, the detail ViewModel tests, the menu goldens) passes with only call-site changes; no golden moves.
- **Abstraction check:** `DetailLink` and `LinkKind` are closed value types with two concrete consumers each (loans now, goals in G6b), not interfaces with implementations to swap; they exist to keep one action path instead of two copies.

**GD12 — UI placement and screens** (on the approved mockup, §12 Q8).
- **More → "Goals"** under "Loans" (`MoreScreen.kt`), supporting text "Savings targets". Routes `goals`, `goals/detail?id=`, `goals/edit?id=` are direct children of `MAIN` beside the loan routes (top-level functions in `ui/nav/GoalRoutes.kt`, as `LoanRoutes.kt`).
- **Goals screen** (`EntityListScreen`): active goals as `EntityRow`s (title = name; supporting "₹10,000 of ₹1,00,000 · by Mar 2027" or "₹10,000 of ₹1,00,000"; trailing the percentage; `ProgressMeter` with the unverified share hatched; `badge` "Reached"); archived goals in the collapsed section. FAB → form. Subtitle "n active".
- **Goal form** (`EditFormScaffold` + `launchSave`): name (`NameField`), target (`AmountField`), target date (`DateField`, optional, clearable), already saved (`AmountField`, optional; blank = 0; hint "Money already set aside before you started tracking"). Create and edit share it; every field is editable.
- **Goal detail** (`CollapsingHeaderScaffold(Dashboard)`): title the name, hero the saved amount with "of ₹1,00,000"; `ProgressMeter`; "10% · ₹90,000 to go · by 31 Mar 2027 · ₹22,500 a month" (or "Reached", or "Target date passed"); "Includes ₹40,000 saved before tracking" when non-zero; **Contributions** (newest 24 as `TransactionRow`s, a transfer as one row, tap → transaction detail, "and n earlier"; empty: "Add a transaction to this goal from its detail"); **History** (G5d). `BottomActionBar(Edit)`; header overflow Archive/Unarchive and Delete (Undo through `UndoDeleteSnackbar` on the list). When the goal is reached, the meter's fill settles with `PftMotion.bouncy` on first draw, skipped under reduced motion; nothing else celebrates.
- **Transaction detail**: a "Goal" fact ("Emergency fund", tap → goal detail; a deleted goal reads "deleted goal", not tappable; an archived goal is still named and tappable); overflow **Add to goal** (any live expense, income or transfer with no goal and not converted), **Remove from goal** (a linked one). Add opens `GoalPickerSheet` (`PftBottomSheet`, active goals by name; none: "No goals yet" with **New goal**, which opens the empty form). **Converted to EMI** is no longer offered on a goal-linked expense (GD5).
- No chip on transaction rows (a contribution changes no total), no Home card, no add-form field (§12 Q3, Q9).

**GD13 — Accessibility.** Each goal row reads name, saved of target, the percentage and "Reached" once; the meter's semantics name the unverified share in words (B-3); every action ≥ 48dp; the reached motion honours reduced motion.

**GD14 — Abstraction check.** New interface: `GoalRepository` only (the core → Room persistence boundary every entity has). New repository read on an existing interface: `TransactionRepository.linkedToGoal`. Everything else is concrete: `GoalService`, `GoalLinks`, `GoalOverview`, the pure `GoalProgress`, `GoalPickerSheet`. Promoted shared blocks, each with two named consumers: `Validation.requireNameFree` (budgets, goals), `LedgerTransactionMapper.toModels` (the loan and goal reads plus `withBudgets`), `DetailLinkMenu` / `DetailLink` (loans, goals). `InMemoryGoalRepository` goes in `:core:ledger` testFixtures. **Rejected:** a generic "link a transaction to X" service over loans and goals (their rules differ: loans are expense-only with two link kinds; goals take any type and resolve a transfer's leg), a `goal_contribution` table (GD4), stored progress (INT-6).

**GD15 — Things a later slice must know.** M1b's matcher must not create a goal link (only the user does). Slice I imports Cashew goal links through `GoalLinks` and the same rules. A future withdrawal (Q1) would need a per-link sign, so it is a new column, not a change of meaning of `goal_id`.

## 4. Data model & schema

**v11 (G2), `MIGRATION_10_11`.** SQL copied from the exported `11.json`, never written from memory. No `CHECK` constraints (rules in core and the mappers). Dates are ISO `yyyy-MM-dd` text.

| Table | Change | Keys and indexes |
|---|---|---|
| `goal` (new) | `MetaColumns` (incl. `archived_at`); `name TEXT NOT NULL`; `target_amount INTEGER NOT NULL`; `target_date TEXT NULL`; `saved_before_tracking INTEGER NOT NULL` | PK `id` |
| `ledger_transaction` | `ALTER TABLE ... ADD COLUMN goal_id TEXT REFERENCES goal(id)` | index on `goal_id`; the entity declares the `ForeignKey` (Room default actions) |

- **`ALTER TABLE`, never a rebuild** (`ledger_transaction` is the FTS4 content table; digest `data-and-core.md`, proven by `MIGRATION_8_9`). The migration writes no content row, so no FTS `rebuild`; `migrate10To11` asserts the eight FTS sync triggers and the audit triggers survive and that search still finds an old title.
- **Mappers fail closed** (message names the column, never the value): a goal with a non-positive or too-large `target_amount`, a negative or too-large `saved_before_tracking`, an unparsable `target_date`; a transaction whose `goal_id` sits on an OUT transfer leg or beside `neutralised_by_loan_id` (via `LedgerTransaction.init`).
- **Audit:** `goal` is an entity table in `AuditedTables`; `goal_id` is an audited key of `ledger_transaction` (`RoomAuditColumnsTest`).
- **Canonical schema:** the core models are canonical; Room entities are DTOs.
- **Next free version:** v12.

## 5. Flows

**Create a goal.** `GoalEditScreen` → `GoalEditViewModel.save()` → `PaiseParser` (via `AmountField`) at the UI boundary → `GoalService.create(draft)` → `runner.inTransaction { requireNameFree(goals.allLive()); writer.create(goal) }` → Room → SQLCipher. One audit entry.

**Add a transfer to a goal.** Transaction detail (opened from either leg) → overflow "Add to goal" → `GoalPickerSheet` → `TransactionDetailViewModel.link(DetailLink.Goal(id))` → `DetailStore` → `DetailGoals.link` → `GoalLinks.link(outLegId, goal)` → `runner.inTransaction { legsOfGroup → live IN leg; writer.update(inLeg) { copy(goalId) } }` → one audited UPDATE of the IN leg.

**Progress.** Goals screen / detail → `GoalOverview.lists(today)` / `detail(id, today)` → `TransactionRepository.linkedToGoal(id)` → `GoalProgress.of(goal, contributions, today)`; the detail's app reader turns each contribution into a `LedgerEntry` (a transfer IN leg through `TransferService.get(groupId)` to a `LedgerEntry.Transfer`, anything else through `TransactionService.get` to a `Single`) for `TransactionRowMapper`.

**Convert a goal-linked purchase.** Transaction detail does not offer Convert; a stale screen that calls `LoanLinks.markConverted` gets `GoalLinked`, shown as its fixed message, nothing written.

## 6. Implementation steps (TDD-ordered)

**Conventions** (as slice F §6):
- Core tests are Kotest FunSpec under `core/ledger/src/test/kotlin/dev/imagh/pft/ledger/goal/`. `InMemoryGoalRepository` goes in `core/ledger/src/testFixtures/kotlin/dev/imagh/pft/ledger/fakes/` and joins `LedgerTestKit`.
- `GoalLinks` and `GoalOverview` tests use the **real** `TransactionService`, `TransferService` and `LoanLinks` over `LedgerTestKit`, and assert stored rows and audit entries, never calls.
- App JVM tests are Robolectric under `app/src/test/kotlin/dev/imagh/pft/app/` with `HostedComposeRule`, `awaitMain`, real in-memory Room through `RoomTestKit`, `PftDatabase.closeWhenIdle()`, a fixed clock (zone `Asia/Kolkata`). Migration tests in `app/src/testDebug/.../data/MigrationTest.kt`.

**Every step:**
- **Start.** Read `docs/learnings/DIGEST.md` and the parts the phase touches (every code PR: `process.md`, `testing.md`; core and Room: `data-and-core.md`; G2 and any lockfile change: `build.md`; screens: `compose-ui.md`, `forms-and-lists.md`); run `graphify query` before reading source; check the step against the base branch and record any drift here first.
- **Tests.** Every Gradle test run through `python3 -I tools/agent/runner.py start <worktree> <tag> <gradle args>` (Bash timeout 600000; `runner.py wait <tag>`); never `./gradlew` test tasks directly, never a `sleep` wait.
- **Proof.** See red first; mutation-check each guard with `runner.py mutate` against its one test class; refusal tests assert **no row and no audit entry**.
- **Wrap-up.** New `*Samples.kt` prefixes go to `mustBeRemoved` (`app/build.gradle.kts`); a learnings entry; `graphify update .` when structure changed.

### Step G0 — Record this plan (docs only)
- **Edits:** this file with the owner's §12 answers; a pointer block under M1a §6 "Slice G" (`:428`) naming §6 here as the replacement for G1/G2; M1a §4 row v11 (`:178`: plus `saved_before_tracking`, archived through `archived_at`); M1a PR row (`:490`); PRD roadmap R-17 widened to "and a goal field" if Q3 is Yes, and a new roadmap row for withdrawals if Q1 is Yes; a learnings entry for §2.2; `graphify update .`.
- **Tier:** T0.

### Step G1 — The goal entity and its lifecycle. Uses GD1, GD2, GD3, GD6, GD9
- **Red:**
  - `GoalTest`: `init` fails closed for a zero and an over-limit target, a negative and an over-limit saved-before amount; `auditFields()` complete via the fake's `AuditFieldsCheck`.
  - `GoalDraftTest` (pure): blank and long name, zero and over-limit target, year 10000 refused, a past target date accepted, saved-before 0 accepted and above the target accepted.
  - `GoalServiceTest`: `create` is one audited CREATE, attributed; a duplicate name (case and spaces ignored) is `DuplicateName("goal")`, an archived goal's name counts, a deleted one's does not; `edit` audits only what changed, a no-op writes nothing, renaming to its own name is allowed; `archive`/`unarchive` audit `archived_at`, again is a no-op; `delete`/`restore` are audited tombstones, and restore re-checks the name; `get` of a deleted goal is null; every refusal writes no row and no audit.
  - `ValidationRequireNameFreeTest`; the existing `BudgetServiceTest` cases for duplicate names unchanged and green after `BudgetService` calls the promoted helper.
  - `GoalProgressTest` (pure): ₹40,000 before + ₹10,000 verified + ₹5,000 unverified of ₹1,00,000 → saved ₹55,000, verified 5 000 bps, unverified 500 bps, left ₹45,000; saved above target → 10 000 bps total, left 0, `reached`; target date 31 Mar 2027 on 22 Dec 2026 → 4 months, `perMonth = ceil(45,000 / 4)`; target month = this month → 1 month; a past date → `targetPassed`, no `perMonth`; reached with a past date → not passed; no date → nulls; an itemised contribution counts its amount once. Properties: `verifiedBps + unverifiedBps ≤ 10 000`, bps match `BigInteger` arithmetic, `perMonth × monthsLeft ≥ left`.
  - App: none.
- **Green:** `core/ledger/src/main/kotlin/dev/imagh/pft/ledger/goal/{Goal,GoalDraft,GoalEdit,GoalRepository,GoalService,GoalProgress,GoalLimits}.kt`; `GoalId` in `ids/Ids.kt` (+ `IdsTest`); `Validation.requireNameFree`; `BudgetService` uses it; `InMemoryGoalRepository`; ledger and budget READMEs.
- **Refactor:** none. `GoalProgress` takes the transactions as given (G4 passes the live linked ones); `goalId` on `LedgerTransaction` does not exist yet, so G1's progress tests pass plain transaction lists.

### Step G2 — Room v11 and the field it carries. Uses §4, GD4 (field and init only)
- **Red:**
  - `MigrationTest.migrate10To11`: the `goal` table; `goal_id` with its index and foreign key; audit triggers and the eight FTS sync triggers survive; a v10 database with transactions, a loan and a rule opens at v11 with `goal_id` null and FTS search still finding an old title. Grep `MigrationTest` for the v10 literals the bump must move (slice F lesson).
  - `data/goal/RoomGoalRepositoryTest`: a goal round-trips (with and without date, archived); each mapper fail-closed case names the column and no value; `allLive` leaves deleted out, keeps archived.
  - `RoomTransactionMapperTest`: `goal_id` round-trips on an expense, an income and an IN leg; on an OUT leg, or beside `neutralised_by_loan_id`, throws.
  - Core `LedgerTransactionTest`: the two new `init` rules; `goal_id` and `loan_id` together accepted; `auditFields` has `goal_id`.
  - `RoomAuditColumnsTest` with `goal` registered.
- **Green:** `app/src/main/kotlin/dev/imagh/pft/app/data/goal/{GoalEntity,GoalDao,GoalMapper,RoomGoalRepository}.kt`; `LedgerTransactionEntity` (column, `ForeignKey`, `Index`) + `LedgerTransactionMapper`; `PftDatabase` (`VERSION = 11`, entity, DAO, KDoc version list); `Migrations.MIGRATION_10_11` + `ALL`; `app/schemas/.../11.json`; `SampleDatabase`; `AuditedTables`; `AppServices.goalRepository`, `goals`; core `LedgerTransaction.goalId` + init + KDoc.
- **Instrumented:** `EncryptedMigrationTest` + `EncryptedDatabaseTest` together on `pft35`; they must fail with "A migration from 1 to 11 was required but not found" when the migration is removed.
- **Refactor:** none.

### Step G3 — Links. Uses GD4, GD5, GD7, GD10
- **Red:**
  - `GoalLinksTest` (real services over `LedgerTestKit`): `link` on an expense and on an income sets `goal_id` in one audited UPDATE; again is a no-op; to another goal moves it; given a transfer's **OUT** leg id, the IN leg carries the link and the OUT leg none, and the same with the IN id; on an archived goal `Archived("goal")`, a deleted goal `Deleted("goal")`, an unknown goal `NotFound`; on a deleted transaction `Deleted`; on a converted purchase `LoanLinked`; an EMI accepted. `unlink` clears it (a transfer: from the IN leg, given either id); unlinked is a no-op; works after the goal is deleted. Every refusal: no row change, no audit. Amount, lines and the loan fields are unchanged after every link (read back).
  - `LoanLinksTest` addition: `markConverted` on a goal-linked expense is `GoalLinked`, nothing written; `linkEmi` on it is accepted.
  - `TransactionServiceGoalTest`: editing a linked expense (amount, title, lines, and expense → income) keeps the link; delete and restore keep it; `TransferService.edit` (accounts swapped) keeps the link on the IN leg.
  - `TransactionRepository.linkedToGoal`: fake and Room (`RoomTransactionRepositoryTest`): live rows only, **`budgetIds` filled** (a linked expense assigned to a MANUAL budget reads it back), another goal's rows absent. The existing `linkedToLoan` tests stay green after the `toModels` move.
  - `FieldStateTest`: `GoalLinked` maps.
- **Green:** first commit moves `toModels` to `LedgerTransactionMapper.toModels` (tests unchanged); then `goal/GoalLinks.kt`; the `GoalLinked` check in `LoanLinks.markConverted` + KDoc; `LedgerError.GoalLinked` + mapping; `linkedToGoal` (interface, fake, two `TransactionDao` queries, Room); `AppServices.goalLinks`.
- **Refactor:** none.

### Step G4 — Goal reads. Uses GD6, GD7
- **Red:** `GoalOverviewTest`: `lists` puts active and archived goals in their sections by name key then id, each with progress counting only live linked contributions (a deleted contribution drops out, a restored one returns; a transfer counts once); `detail` holds the newest 24 newest first with the total count, progress over all of them; `detail` of a deleted goal is null, of an archived goal present; a read writes nothing.
- **Green:** `goal/{GoalOverview,GoalLists,GoalSummary,GoalDetail}.kt`; `AppServices.goalOverview`; ledger README "Public interface" complete for `goal/`.
- **Refactor:** none.

### Step G5a — Mockup, then the Goals screen. Uses GD12, GD13; §12 Q8
- **First (T0, owner review):** `docs/plans/2026-12-22-m1a-slice-g-goals-mockups.html` in the Cobalt look: Goals screen (active, reached, archived), form, detail (with pace, reached, passed, contributions incl. a transfer, history), transaction detail Goal fact, overflow and picker. Build only after the owner approves; record the decisions in the memory and here.
  - **Approved by the owner on 2026-12-24**, as drawn: (1) amounts show paise, as the rest of the app does (this overrides the whole-rupee examples in this plan's text and Red lists); (2) the meter is neutral while saving and positive when reached, with no new tone; (3) unverified money is hatched, with the amount in words under a list row's meter and in the note under the detail's hero; (4) "Reached" sits beside the name; (5) the detail header shows the name only, with "Archived" for an archived goal; (6) row tiles use `PftSymbol.SAVINGS` (the mockup's target circle is a stand-in). More rows stay without icons.
- **Red:** `GoalsFlowTest` (nav host, real Room, fixed clock): More → "Goals" opens the screen; an active goal reads its name, "₹10,000 of ₹1,00,000 · by Mar 2027", "10%" and its meter; a reached goal has the "Reached" badge; an archived goal sits in the collapsed section; empty state with the add action. `GoalRowMapperTest` (unit). Accessibility per GD13.
- **Green:** `ui/goals/{GoalsScreen,GoalsViewModel,GoalRowMapper,GoalTexts}.kt`; `ui/nav/GoalRoutes.kt`, `Routes.GOALS`; `MoreScreen` row (`PftSymbol.SAVINGS` if the row draws a symbol; no new symbol); strings.
- **Phases:** state; screen; goldens; docs.

### Step G5b — The goal form. Uses GD2, GD12
- **Red:**
  - `GoalEditFlowTest`: from the FAB, create "Emergency fund, ₹1,00,000, 31 Mar 2027, already saved ₹40,000" → listed with "₹40,000 of ₹1,00,000"; a duplicate name refused on the name field; target "0" and "1,00,00,00,00,001" refused inline; already saved blank saves 0; the target date cleared saves none; on edit every field is editable and a target change writes one UPDATE.
  - `GoalEditViewModelTest`: each `LedgerError` lands on its field; an unexpected exception shows the fixed message, keeps the text, logs `EntitySaveFailed(kind = GOAL)` only.
- **Green:** `ui/goals/{GoalEditScreen,GoalEditViewModel,GoalEditUiState,GoalEditRules}.kt`; route `goals/edit?id=`; `EntityKind.GOAL`; the Goals FAB opens the form.
- **Phases:** state, rules and ViewModel; screen and goldens; docs.

### Step G5c — The goal detail. Uses GD6, GD7, GD12, GD13
- **Red:** `GoalDetailFlowTest`: tapping a goal opens its detail (title, hero, meter, "55% · ₹45,000 to go · by 31 Mar 2027 · ₹11,250 a month", "Includes ₹40,000 saved before tracking"); contributions list an income, an expense and a transfer (one row), tap → transaction detail; "and n earlier" past 24; a reached goal reads "Reached" and draws the full meter (reduced motion: no animation, asserted through the motion setting); a past date reads "Target date passed"; Archive → "Archived" and back on the list's second section; Unarchive; Delete → back to the list with Undo, and Undo restores it with its contributions counted again; an unknown id pops with the fixed notice "That goal no longer exists". `GoalDetailMapperTest` (unit).
- **Green:** `ui/goals/{GoalDetailUiState,GoalDetailReads,GoalDetailMapper,GoalDetailTexts,GoalDetailViewModel,GoalDetailScreen,GoalDetailBody,GoalDetailActions,GoalDetailRoute}.kt`; route `goals/detail?id=` (top-level `goalDetail(id)` in `GoalRoutes.kt`); `GoalDetailReads` builds each contribution's `LedgerEntry` (GD7 flow) in the read's one transaction.
- **As built:** contribution rows show their date ("Dec 5", with the year when not this year; `TransactionRowModel.date`); a transfer keeps the standard row; `goalDetail` lives in `Routes.kt`. **For G6b:** the detail leaves `goal_not_found` on the entry underneath, so the transaction detail must consume it; a goal deleted from a detail opened there has no Undo there.
- **Phases:** state; screen; goldens; docs.

### Step G5d — Goal history. Uses GD8; INT-2
- **Red:** `RoomAuditQueriesTest.forGoal`: the goal's entries in `(at, id)` order and none of another goal's; a deleted goal's rows returned. `GoalHistoryMapperTest`: every GD8 row, "unknown" for an unreadable value, an UPDATE with nothing visible dropped, adding a contribution writes no goal row (History unchanged).
- **Green:** `AuditQueries.forGoal` + `RoomAuditQueries`; `ui/goals/{GoalHistoryMapper,GoalHistorySource,GoalHistoryTexts}.kt`; the detail's History section.
- **Phases:** query and mapper; section and goldens; docs.

### Step G6a — Reshape the detail's link plumbing (no behaviour change). Uses GD11. Parallel with G1..G5d
- **Red:** none new: this is a refactor under existing tests. Before touching code, run `TransactionLoanFlowTest`, the detail ViewModel tests and the menu goldens green; they are the guard.
- **Green:** `DetailLink`, `LinkKind`, `TransactionDetailViewModel.link`/`unlink`, `DetailLinks(loans)`, `DetailLinkMenu`; call sites in `TransactionDetailScreen`, `LoanPickerHost`, `DetailLoanActions`; tests change call sites only.
- **Refactor:** this step is the refactor. No golden may move; a moved golden is a behaviour change and stops the PR.
- **Phases:** one build phase; docs (app README only).

### Step G6b — Goal actions on the transaction detail. Uses GD4, GD5, GD8, GD10, GD12
- **Red:**
  - `TransactionGoalFlowTest`: an expense, an income and a transfer each offer Add to goal; adding shows the "Goal" fact (tap → goal detail) and the goal's contributions gain it with progress up; Remove clears both; a transfer opened from the incoming leg's row shows the same fact; a converted purchase offers no Add to goal; a goal-linked expense offers no Converted to EMI but still Link to a loan; a deleted goal reads "deleted goal", not tappable, Remove still offered; the picker lists active goals only, and with none offers New goal (opens the empty form); a stale screen whose goal was archived meanwhile shows the fixed refusal, writes nothing, logs nothing.
  - `TransactionDetailViewModelTest` additions: `link(DetailLink.Goal)` gated by `goalActions`; `GoalLinked`, `LoanLinked` and `Archived("goal")` are answers (refusal message), not failures.
  - `TransactionHistoryMapperTest`: "Added to goal Emergency fund", "Removed from goal", a move reads as added to the new goal; an unknown goal id reads "unknown".
- **Green:** `TransactionDetail.goalId` (IN leg first) and `goalActions`; `loanActions` drops `CONVERT` when `goalId` is set; `DetailGoals(links, goals, overview)`; `DetailRead`/`UiState` `goalFact`, `goalChoices`; `ui/goals/GoalPickerSheet.kt`; `DetailLinkMenu` items; `TransactionHistoryMapper` `goal_id`; `RecordNames.goals` + `goal(id)` (`AppServices.recordNames`); `HistoryNames`/`HistoryRefs` `goals`; `EntityAction.LINK_GOAL`, `UNLINK_GOAL`; `GoalLinked` string.
- **Phases:** state and history mapper; fact, menu and sheet; goldens; docs.
- **Left by G5c:** consume `goal_not_found` on the transaction detail (the goal detail leaves it on the entry underneath); a goal deleted from a detail opened from there has no Undo there, so decide what it shows.
- **Left by G3, also do here:** add `GoalLinked` and its string to `formMessageRes()`; add it to the `purchaseRefused` branch in `ui/loans/LoanEditRules.refusedBy`; stop offering Convert to EMI on a goal-linked expense; add `it.goalId == null` to `ConvertRequest.purchase()` in `ui/loans/LoanConvert.kt`; handle `GoalLinked` in `DetailLoans.convert`; update the `AppServices.goalLinks` KDoc ("No screen calls it yet").

**As built (G6b).**
- Built as above. `ItemsList` moved to `TransactionDetailItems.kt`; `ReturnedMessages` and a shared `goalReturned(entry)` serve the Goals list and the detail.
- The detail consumes `goal_not_found` and `goal_deleted`, and offers Undo for a goal deleted from a detail opened from it; the offer ends on leaving.
- A missing or deleted goal refusal reuses "That goal no longer exists". New strings: "That goal is archived" and the link and unlink failure messages.
- Menu order: goal items, then loan items (as the mockup).
- Picker rows show the Goals list's silent `PftSymbol.SAVINGS` tile (mockup panel 16; added at the owner's request), the name and "saved of target · Reached" (the loan picker has no tile). New goal in the empty picker is the shared `EmptyState` button.
- Both pickers now clear their saved "picking" state once the action is no longer offered.
- `TransactionDetailViewModel` is at detekt's 10-function limit.

### Step G-final — Integrate
- `docs/features/goals.md` checked against the emulator (§11); "As built (G)" in M1a; root README status and schema v11; graph refreshed; then `feat/m1a-goals` → `main`.

### PR breakdown (incremental — required)

**Target branch.** Base feature branch **`feat/m1a-goals`**, cut from `main` at `28880f0` or later. Slice PRs target it from short branches `feat/m1a-goals-<step>`; G-final merges it to `main`. G0 is a docs PR straight to `main`.

| PR | Scope (steps) | Target | Depends on | Tier (CLAUDE.md §8) | Why it's independently reviewable |
|----|---------------|--------|------------|---------------------|-----------------------------------|
| G0 | this plan, the owner's answers and the pointers | `main` | — | T0 docs only | one document |
| G1 | goal entity, `GoalService`, `GoalProgress`, `requireNameFree` promotion | base | G0 | T2 entity pattern, pure calculator with property tests | one entity, core only |
| G2 | Room v11, `goal` table, `ledger_transaction.goal_id`, `LedgerTransaction.goalId` + init | base | G1 | T3 schema; `ALTER TABLE` on the FTS content table | one migration and the field it carries |
| G3 | `toModels` move, `GoalLinks`, `linkedToGoal`, `GoalLinked` guard in `LoanLinks` | base | G2 | T3 writes on transaction rows; `data/`; a money invariant (GD5) | links only |
| G4 | `GoalOverview` reads | base | G3 | T2 reads over fakes | reads only |
| G5a | mockup (T0, first), Goals screen, More row | base | G4 | T1 follows the Loans screen | one screen |
| G5b | goal form | base | G5a | T2 untrusted input (amounts, dates) | one form |
| G5c | goal detail, archive, delete with Undo, reached motion | base | G5b | T2 screen, accessibility (motion) | one screen |
| G5d | goal history | base | G5c | T3 (T2 + `data/` bump, as F6d) | one query and one mapper |
| G6a | detail link plumbing reshape, no behaviour change | base | G0 (parallel with G1..G5d) | T2 refactor of a shared screen under goldens | one refactor, provable by unchanged tests |
| G6b | goal fact, actions, picker, history words on the transaction detail | base | G6a, G4 (ordered after G5c so the fact can open the detail) | T2 screen, untrusted route and picker ids | one detail section |
| G-final | slice G → `main` | `main` | G1–G6b | T0 merge, docs | one capability |

Twelve PRs, one session each (CLAUDE.md §8). G6a runs in parallel with anything after G0; everything else is sequential.

**Build phases** (`/orchestrate-pr` step 2: a fresh developer per phase, then docs on Sonnet `medium`):
- **One build phase, then docs:** G1, G3, G4, G6a.
- **G2:** (1) core field and init with its tests; (2) Room entity, DAO, `MIGRATION_10_11` from the exported `11.json`, `migrate10To11`, mappers, repository, wiring; then docs (ER diagram regenerated with `python3 tools/erdiagram/erdiagram.py`).
- **G5a..G6b:** the phases listed in each step; G5a's mockup is its own session step.
- **G0, G-final:** T0, no developer.

## 7. Test plan

**Unit (core, Kotest, ≥ 90% on `:core:ledger` and `:core:budget`):** goal model and draft (ranges, fail closed, complete audit fields); `GoalService` lifecycle and name uniqueness; `Validation.requireNameFree` (and the unchanged budget tests); `GoalProgress` (named cases, exact sums, `BigInteger` property, pace); `LedgerTransaction.init` goal rules; `GoalLinks` (every rule, the transfer leg resolution, every refusal writes nothing, amount and lines untouched); the `LoanLinks` guard; edits keep the link; `GoalOverview`.

**Integration (app, Robolectric, real in-memory Room):** `migrate10To11`; repositories and mappers (fail closed); `linkedToGoal` with budget ids; `forGoal`; flow tests for the Goals screen, form, detail, history and the transaction detail actions (including transfers and the converted/goal exclusion); the G6a refactor under the unchanged F7a tests and goldens. **Instrumented on `pft35`:** encrypted migration 1 → 11.

**Edge and failure cases:** a transfer linked from either leg; a transfer edited with accounts swapped; an itemised contribution; a contribution deleted and restored; saved-before above the target; a target date this month and in the past; a deleted and an archived goal with contributions; a stale picker on an archived goal; a converted purchase offered a goal; a goal-linked expense offered conversion; an EMI as a contribution; sums near `MAX_AMOUNT` (overflow throws, never wraps).

**Acceptance criteria → tests**

| AC | Test |
|---|---|
| G-1 name, target, optional date | `GoalDraftTest`, `GoalServiceTest`, `GoalEditFlowTest` |
| G-1 progress derived from linked contributions | `GoalProgressTest`, `GoalOverviewTest` (deleted contribution drops out, transfer once), `GoalDetailFlowTest` |
| G-2 transactions linked as contributions | `GoalLinksTest`, `TransactionGoalFlowTest`, `RoomTransactionRepositoryTest` (`linkedToGoal`) |
| B-3 / L-6 unverified shown apart | `GoalProgressTest` (split), `GoalsFlowTest` (hatched share in semantics) |
| LN-5 rule kept (nothing counted twice) | `GoalLinksTest` (converted refused), `LoanLinksTest` (`GoalLinked`), `LedgerTransactionTest` |
| INT-2 / L-8 audited, attributed | `shouldHaveAudited` in every service test; `GoalHistoryMapperTest`; `TransactionHistoryMapperTest`; `RoomAuditColumnsTest` |
| INT-3 tombstones | `GoalServiceTest` (delete/restore), `GoalDetailFlowTest` (Undo) |
| INT-6 derived totals only | `GoalProgressTest` (nothing stored), `GoalOverviewTest` (computed per read) |
| CLAUDE.md §3.7 no content in logs | `LogEventShapeTest`, `LoggingScanTest` |

## 8. Security considerations

- **Untrusted input:** form text (name), amounts (`PaiseParser` via `AmountField`), the date (`DateField`); all validated again in core. Route arguments (`id`) and the picker's goal id are untrusted text: an unknown or deleted id pops with a fixed notice, and `GoalLinks` judges the goal itself.
- **Fail closed:** mappers refuse inconsistent rows without echoing values; `init` blocks refuse a goal on an OUT leg and a converted contribution; a refused write leaves no row and no audit; overflow throws.
- **Invariants (CLAUDE.md §3.8):** a link never changes the amount, lines or payment facts (read back in tests); a converted purchase is never counted (GD5); nothing is linked, archived or deleted without a user action; every change is audited.
- **Privacy:** goal names, amounts and dates never reach a log or an error message; `LogEvent`s are enums only.
- **Queries:** Room DAOs with bound arguments only; no `@RawQuery` added.
- **Android surface:** no new permission, component, dependency or network; screens inherit `FLAG_SECURE`.
- **Per PR:** G2 migration from exported JSON and encrypted migration on `pft35`; G3 `GoalLinks` is the only writer of `goal_id` (reviewer greps for `goalId =` in `copy(` outside it); G5b..G6b no exception text shown or logged.

## 9. Documentation updates (all required surfaces)

| Surface | What | Step |
|---|---|---|
| Inline KDoc | every public class and function in `goal/`; `LedgerTransaction` (writer of `goal_id`, init rules); `LoanLinks.markConverted` (`GoalLinked`); `Validation.requireNameFree`; `LedgerTransactionMapper.toModels`; Room entity, DAO, mapper; new composables | each |
| `core/ledger/README.md` | `goal/` (model, service, links, progress, reads), `GoalLimits` under Configuration, the contribution rules (any type, transfer IN leg, never converted), `linkedToGoal`, `forGoal`, `RecordNames.goal`, `requireNameFree`, `GoalLinked` | G1, G3, G4, G5d, G6b |
| `core/budget/README.md` | the name rule now comes from `Validation.requireNameFree` | G1 |
| `app/README.md` | `data/goal`, v11, `ui/goals`, More row, goal routes under `MAIN`, the detail link plumbing (`DetailLink`, `DetailLinks`, `DetailLinkMenu`), transaction detail goal actions | G2, G5a–G6b |
| `docs/features/goals.md` (new) | what a goal is, the fields, already saved, what can count (income, expense, transfer once; never a converted purchase; an expense still counts in spending and budgets), progress, unverified share, pace and its month rule, reached, archive, delete and Undo, what is not built (withdrawals, add-form field, Home card, auto-linking from recurring) | G5a–G6b |
| `docs/features/transactions.md` | the Goal fact and actions | G6b |
| `docs/features/loans-and-emis.md` | a goal's contribution cannot be converted; an EMI can count towards a goal | G3, G6b |
| `docs/architecture/data-model.md` | v11 table and column, the link rules, `ALTER TABLE`; regenerate the ER diagram (`python3 tools/erdiagram/erdiagram.py`; the `erdiagram-fresh` push hook fails otherwise) | G2 |
| `docs/architecture/code-structure.md` | `ledger/goal/`, `app/data/goal/`, `app/ui/goals/` | G1, G2, G5a |
| `docs/architecture/overview.md` | goals in the ledger and their one link writer | G3 |
| `docs/plans/2026-10-28-m1a-core-ledger.md` | pointers (G0); "As built (G)" (G-final) | G0, G-final |
| `docs/PRD.md` | roadmap R-17 widened and a withdrawal row, per the §12 answers | G0 |
| `docs/learnings/README.md` + `docs/learnings/digest/data-and-core.md` | one entry per PR; digest lines for standing rules (`GoalLinks` is the only writer of `goal_id`; a transfer's goal is on its IN leg; a converted purchase is never a contribution; the second `ALTER TABLE` on the FTS content table) | each |
| Root `README.md` | status, schema v11 | G-final |

## 10. Risks & mitigations

| Risk | Impact | Mitigation |
|---|---|---|
| A transfer counted twice (both legs linked) | goal overstated | one writer that resolves the IN leg; `init` refuses a goal on an OUT leg; tests from both leg ids |
| A converted purchase counted towards a goal | LN-5 double count | GD5's three-way rule; tests on both link points and the model |
| `TooManyFunctions` / `LongParameterList` mid-PR | stalled G3, G6b | `toModels` move (G3 first commit) and G6a reshape decided up front (§2.1, GD11) |
| G6a changes behaviour unnoticed | a loan action regresses | refactor-only PR; F7a flow tests and goldens must pass unchanged; any moved golden stops it |
| Room's validation refuses the `ALTER TABLE ... REFERENCES` column | G2 blocked | already proven by `MIGRATION_8_9`; never rebuild the content table |
| Pace confuses ("a month" while the month is half gone) | trust | the rule (this month counts) is in the feature doc and the owner confirms it (Q6); the figure rounds up, never down |
| A goal-linked expense edited to an income or a transfer | surprising progress | income keeps counting (allowed, Q1); an expense cannot become a transfer (C rule), so no case is left |
| Slice I or M1b writes links its own way | silent link | GD15 forward note; digest line "only `GoalLinks` writes `goal_id`" |

## 11. Rollout & verification

1. After each PR: `check --no-build-cache` green through `runner.py start`, coverage ≥ 90% on `:core:ledger` and `:core:budget`.
2. After G2: `migrate10To11` on the JVM; `EncryptedMigrationTest` + `EncryptedDatabaseTest` on `pft35` against a v10 database holding real-shaped (redacted) data; the pre-migration backup is written; search still finds an old transaction.
3. After G5c..G6b on `pft35` (debug build), emulator date 22 Dec 2026 (`adb root` first), driven with `tools/agent/ui.sh list` / `ui.sh tap <text>`:
   - More → Goals → create "Emergency fund, ₹1,00,000, by 31 Mar 2027, already saved ₹40,000": the list reads "₹40,000 of ₹1,00,000 · by Mar 2027" and 40%;
   - add a ₹10,000 transfer HDFC Savings → SBI Savings; open it from the SBI row, Add to goal → Emergency fund: the goal reads ₹50,000, 50%, "₹12,500 a month"; open the same transfer from the HDFC row: the same Goal fact; the goal's contributions show one row;
   - add a ₹5,000 income and add it to the goal: 55%; mark a recurring-generated (unverified) ₹2,000 expense as a contribution: the meter shows a hatched share;
   - edit the transfer's amount to ₹12,000: still linked, 57%; delete it: 45%; Undo: back;
   - convert a ₹60,000 card purchase to EMI: Add to goal is not offered on it; add a fresh expense to the goal: Converted to EMI is not offered on it;
   - set already saved to ₹90,000: "Reached", the meter settles once (and not with Remove animations on);
   - archive the goal: in the Archived section, the picker no longer lists it, its contributions still count; delete it, Undo: back with its contributions.
4. G-final: the feature doc matches the emulator; graph refreshed.
5. **Rollback:** each PR reverts on the base; after G-final, reverting leaves the v11 table and column unused (Room never downgrades), so a forward fix is preferred. Reverting G6a alone restores the F7a shape exactly.

## 12. Open questions

**Answered by the owner on 2026-12-22:** every recommended default is accepted, so the text above needs no change.

| # | Question | Answer |
|---|---|---|
| Q1 | **What counts.** Any income, expense or transfer can be a contribution (a transfer once, stored on the incoming leg), and every contribution **adds** to the goal. Withdrawals that reduce a goal are not built in G (a roadmap row; they would need a per-link sign)? | **Yes** (owner, 2026-12-22) |
| Q2 | Record an "already saved" amount on a goal (money set aside before tracking, like a loan's EMIs paid before), counted as verified, editable at any time? | **Yes** (owner, 2026-12-22) |
| Q3 | Add and remove contributions from the **transaction detail only** in G: no goal field in the add form and no goal filter (roadmap R-17 widened to goals)? | **Yes** (owner, 2026-12-22) |
| Q4 | A purchase converted to EMI can never count towards a goal, and a goal's contribution cannot be converted until it is removed from the goal ("Remove it from its goal first")? | **Yes** (owner, 2026-12-22) |
| Q5 | Goal names unique among goals that are not deleted (archived ones included), ignoring case, as for budgets? | **Yes** (owner, 2026-12-22) |
| Q6 | Show the pace "₹x a month" when a target date is ahead, counting **this month** as one of the months left (31 Mar on 22 Dec → 4 months), rounded up? | **Yes** (owner, 2026-12-22) |
| Q7 | Reached goals stay active (a "Reached" badge; never archived by themselves); archive hides a goal from the picker but its contributions keep counting; delete leaves its contributions linked ("deleted goal") and Undo restores everything? | **Yes** (owner, 2026-12-22) |
| Q8 | An HTML mockup of the screens for your review before G5a? | **Yes** (owner, 2026-12-22) |
| Q9 | No Home card for goals, no transaction-row chip and no automatic linking from a recurring rule (a monthly SIP) in G; each can be a later roadmap item? | **Yes** (owner, 2026-12-22) |
