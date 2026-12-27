# `:core:ledger` — the ledger foundations

## Purpose

The core of the household ledger: client-generated ids, who-is-using-this-device (identity), the
audit trail and the one audited write path, atomic transactions, shared validation, and runtime
settings. This is the **foundation** (plan step A3); accounts, categories, tags, transactions,
loans and goals were added to this module by later slices, composed from the building blocks
below. **Accounts** are the first entity built on them (slice B1b, package `account`), **categories**
the second (slice B3a, package `category`, with first-run seeding in `setup`) and **tags** the third
(slice B5a, package `tag`). **Transactions** and their lines (items) are the fourth (slices C1a and
C1b, package `transaction`). **Loans** (slice F, package `loan`) followed, and **goals** (slice G, package
`goal`) followed: G1 is the goal, its lifecycle and its progress, and G2 adds `LedgerTransaction.goalId` (`app`
stores both), G3 the links (`GoalLinks`) and G4 the reads (`GoalOverview`); `app` has the goals list, form and detail
(G5a to G5c), G5d adds the goal's history (`AuditQueries.forGoal`), and G6b adds the goal actions on
`app`'s transaction detail (with `RecordNames.goal`).
Pure Kotlin/JVM, no
Android imports, no third-party runtime dependency (only `:core:money`).

## Responsibilities & boundaries

- **Owns:** UUIDv7 and name-based ids; typed id classes; `EntityMeta` (attribution and lifecycle
  columns); the audit model, diff and the `AuditedWriter`; the `TransactionRunner` contract;
  `LedgerError` and `Validation`; users, devices and first-run setup; audited app settings;
  accounts (`AccountService`); categories (`CategoryService`, the default set and the `icon_key`
  grammar); tags (`TagService`); transactions and their lines (`TransactionService`, `Breakdown`,
  `TransactionLines`); goals (`GoalService`, `GoalProgress`, `GoalLinks`, `GoalOverview`); first-run setup (`FirstRunService`); and the repository interfaces for all of these.
- **Does not own:** persistence (Room implements the interfaces in `app`, built in A4a; SQLCipher follows in A4b),
  UI, logging, serialisation of audit `changes` (`app` does that with `org.json`), money
  representation (`:core:money`). Budget and recurring logic live in `:core:budget` and
  `:core:recurring`, which depend on this module.
- **Layering:** UI -> ViewModel -> service -> repository -> db. Services contain business rules;
  repositories hold none. The only interfaces here are the swap boundaries `core` and `app` meet
  at: `EntityRepository`, `IdentityRepository`, `AppSettingsRepository`, `AccountRepository`,
  `CategoryRepository`, `TagRepository`, `LoanRepository`, `GoalRepository`, `TransactionRepository`, `TransactionLineRepository`, `AuditLog` and `TransactionRunner` (CLAUDE.md abstraction bar). Everything else is concrete.
- **Untrusted input:** `Validation`, `IdentityService`, `SettingsService`, `TransactionDraft.validated()`
  and `Breakdown.of` are the boundary for user-typed text and amounts. They trim, bound and type it before anything is stored.

## Public interface

Package root `dev.imagh.pft.ledger`. The **reusable building blocks** (plan §3.4) that every
entity step composes instead of re-implementing:

| Building block | Package | What it gives an entity step |
|---|---|---|
| `EntityMeta<Id>` | `entity` | id, `createdAt`/`updatedAt`, `createdByUserId`/`createdOnDeviceId`, `deletedAt` (tombstone), `archivedAt`; `isDeleted`/`isArchived`/`isActive`. Composed as `meta` into every model |
| `LedgerEntity<Id, Self>` | `entity` | `meta` + `withMeta(...)`; implemented by each entity data class so `AuditedWriter` can stamp it |
| `Auditable` | `entity` | `auditType`, `auditId`, `auditFields(): Map<String, String?>`; the diff works on it, no reflection |
| `EntityRepository<T, Id>` | `entity` | `entityType` (the entity's `auditType`, used to name it in `NotFound`), `get` (tombstones included), `getLive` (tombstones excluded; archived included), `insert`, `update`; each entity's repository extends it with its own queries |
| `AuditedWriter` | `audit` | `create`, `update`, `delete`, `restore`, `archive`, `unarchive`: one transaction, attribution from the current identity, the diff and the audit entry; a no-op writes nothing |
| `AuditDiff`, `AuditEntry`, `FieldChange`, `AuditAction`, `AuditSource`, `AuditLog`, `AuditRecorder` | `audit` | the immutable trail: `diff(old, new)` of field text, the entry model, the insert-only `AuditLog` boundary, and the single place an entry is built |
| `TransactionRunner` | `tx` | `inTransaction { ... }`: atomic, nestable; Room's `withTransaction` in `app` |
| `Validation`, `LedgerLimits`, `LedgerError` | `validation` | `requireName`, `requireOptionalName` (blank -> null), `requireAmount` (positive), `requireBalance` (signed, zero allowed, bounded by `MAX_AMOUNT` either way), `requireLive`, `nameKey` (the one "same name ignoring case" comparison, used by categories, tags, budgets and goals), `requireNameFree(live, name, except, what, nameOf)` (the "name is free" check of budgets and goals: `DuplicateName(what)` if a record in `live` other than `except` has the name; pass the records that are not deleted and call it in the write's transaction); the static limits; the sealed error vocabulary (add new cases here) |
| `Uuid7`, `NameBasedId`, `UserId`/`DeviceId`/`AuditEntryId`/`AccountId`/`CategoryId`/`TagId`/`TransactionId`/`TransactionLineId`/`BudgetId`/`BudgetRevisionId`/`RecurringRuleId`/`OccurrenceId`/`LoanId`/`GoalId` (`GoalId` is slice G's, G1; `LoanId` is slice F's, F1; `BudgetId` and `BudgetRevisionId` are slice D's, D2a; `:core:budget` builds on them), `EntityId` | `ids` | time-sortable ids, deterministic UUIDv5 ids (`NameBasedId.of("recurring-transaction", ruleId, dueDate)`), typed ids (each slice adds its own, implementing `EntityId`) |
| `IdentityService`, `Identity`, `UserProfile`, `Device`, `IdentityRepository` | `identity` | `initialise` / `initialiseForExistingUser` (first run), `currentIdentity()`, `requireIdentity()`, `users()`, `device(id)` (C5a: any device by id, for the history's "on Pixel"; null if unknown) |
| `SettingsService`, `AppSetting`, `AppSettingsRepository`, `SettingKeys` | `settings` | audited runtime settings: `get(key)`, `set(key, value)` |
| `AccountService`, `Account`, `AccountType`, `AccountDraft`, `AccountLists`, `AccountRules`, `AccountRepository` | `account` | accounts (PRD L-4): `create(draft)`, `edit(id, draft)`, `archive`/`unarchive`, `delete`/`restore`, `active()`, `all()`, `lists()` (active and archived, each sorted by name ignoring case, then by creation order); `AccountRules.requireMaskedIdentifier(text)` is public so a form can check the last four with core's rule. `AccountRepository` adds `allLive()` to `EntityRepository` |
| `CategoryService`, `Category`, `CategoryLists`, `CategoryKind`, `CategoryDraft`, `CategoryColour`, `CategoryIcon`, `SystemCategory`, `DefaultCategories`, `DefaultCategory`, `CategoryRepository` | `category` | categories (PRD L-2): `create(parentId, kind, draft)`, `edit(id, draft)` (name, colour, icon only), `reorder(parentId, kind, orderedIds)`, `archive`/`unarchive`, `delete`/`restore`, `pickable(kind)`, `lists(kind)` (for a list screen: `CategoryLists(active, archived)`, B4a), `seedDefaults()`. `CategoryColour` is the 12 permanent palette keys (`fromStored`: unknown becomes slate); `CategoryIcon` is `Symbol(key)` / `Emoji(text)` with `toStored()`, `parse(stored)` and `isValid`, the one home of the `icon_key` grammar (the app's `GlyphSource` delegates to it). `CategoryRepository` adds `allLive()` and `bySystemKey(key)` to `EntityRepository`. `CategoryTree` (sorting, sibling checks, picker order) is plain functions over `allLive()`, unit-tested without a repository; the object is public for one function, `withChildren(all, ids)` (ids plus the sub-categories of each, archived ones included), shared with `:core:budget` and `TransactionFilter.categoryScope`, and every other member is `internal` |
| `TagService`, `Tag`, `TagLists`, `TagRepository` | `tag` | tags (PRD L-3): `create(name)`, `edit(id, name)` (rename), `archive`/`unarchive`, `delete`/`restore`, `lists()` (active and archived, each sorted by name ignoring case, then by id), `pickable()` (the active list). `TagRepository` adds `allLive()` to `EntityRepository`. The service takes a `TransactionRunner` for the check-then-write name rule |
| `TransactionService`, `LedgerTransaction`, `TransactionLine`, `TransactionType`, `Direction`, `TxnState`, `TxnSource`, `TransactionDraft`, `LineDraft`, `Breakdown`, `TransactionWithLines`, `TransactionLines`, `AssignableBudgets`, `TransferService`, `TransferDraft`, `Transfer`, `Provenance` (internal), `TransactionRepository`, `TransactionLineRepository` | `transaction` | transactions (PRD L-1, L-5, L-6, L-9, L-11), slices C1a, C1b and C2: `create(draft)`, `edit(id, draft)`, `delete`/`restore` (the transaction only; its lines stay; a transfer leg acts on **both legs**), `markVerified(id)` (refused on a transfer leg), `get(id): TransactionWithLines?` (live only, lines by position, then id). E2a adds `TransactionService.createRecurring(id, draft, confirmed)` and `TransferService.createRecurring(groupId, draft, confirmed)` (see *Recurring entry points* below). A transaction holds the payment facts and **one or more lines** hold the classification (category, tags, note). `Breakdown.of(total, drafts)` is the pure check of a split (count, amounts, notes, distinct ids, exact sum). `TransactionLines(writer, lines, categories, tags, ids, budgets)` is the line logic the transaction and transfer services share (create, reconcile, the reference checks and the sum re-check): its constructor is public so `app` can wire it, its operations are `internal`. `TransactionLineRepository` adds `liveLinesOf(txnId)` (no order promised), `isCategoryInUse(id)` and `isTagInUse(id)` (a live line of a live transaction uses it); `TransactionRepository` adds `isAccountInUse(id)` (a live transaction is on it), `legsOfGroup(groupId)` (every transaction of a transfer group, tombstones included, no order promised), `linkedToLoan(id)` (F3a, see `LoanLinks`) and `linkedToGoal(id)` (G3: the **live** transactions with `goal_id` equal to the goal, whatever the goal's state, in no defined order, a transfer once as its incoming leg, each with `budgetIds` filled). `TransferService.create(TransferDraft): Transfer` and `edit(groupId, TransferDraft): Transfer` write a transfer (C2, see Behaviours), and `get(groupId): Transfer?` (C4b) reads a live transfer back with both legs and their lines in one transaction (null if unknown or deleted; fails closed with `IllegalStateException` on a group that is not one OUT and one IN leg, or a leg without exactly one line), which the edit form opens a stored transfer from; `LedgerTransaction.budgetIds` and `TransactionDraft.budgetIds` carry a transaction's budget assignments (D3b, see Behaviours); delete and restore of a transfer go through `TransactionService`. `AccountService`, `CategoryService` and `TagService` take these repositories to refuse a delete with `LedgerError.InUse(what)`. Create and edit take 1 to 50 lines (itemising, C1b) |
| `TransactionQueries`, `SpendingQueries`, `TransactionFilter`, `LedgerEntry` (`Single`, `Transfer`), `LedgerEntries`, `Totals`, `MonthPage`, `SearchPage`, `TimeWindow`, `AccountBalances` (+ `AccountMovement`), `TransactionSort`, `MonthSpan`, `RecentEntries`, `SearchText`, `RecordNames`, `AuditQueries` | `query`, `audit` | the **read side** of transactions (slice C C3a and C3c, plan D5; no `Flow`, snapshots only). `TransactionQueries` is the persistence boundary (Room in `app`): `month(month, zone, filter = TransactionFilter(), sort = TransactionSort.DEFAULT): MonthPage` (entries in `sort` order, newest payment first by default, plus `Totals(expense, income)`, never capped), `search(filter, zone, sort = TransactionSort.DEFAULT): SearchPage` (at most `LedgerLimits.MAX_SEARCH_RESULTS = 500` entries, `truncated`, the sort applied before the cap), `recent(limit): List<LedgerEntry>`, `entryMonthSpan(zone): MonthSpan?` (C3c), `accountBalances(): Map<AccountId, Paise>` and `accountBalance(id)` (`NotFound("account")` for a deleted or unknown account). `TransactionFilter` (with `createdBy: Set<UserId>`, empty = everyone, and the text filters `text`, `titleText`, `noteText`, C3b) is a validated value (`LedgerError.InvalidRange` for `from` after `to`, `amountMin` above `amountMax`, or a date outside years 1 to 9999; `copy()` is checked too) with the pure helpers `categoryScope(allCategories)`, `matchesLine(line, scope)`, `hasLineFilter` and `window(zone, month?): TimeWindow` (built on `TimeWindow.ofDates`). `TimeWindow.ofDates(first, lastInclusive: LocalDate?, zone)` (slice D D2a) is `[first at start of day, lastInclusive + 1 at start of day)` in the zone, **the one place a calendar date becomes epoch milliseconds**; a null `lastInclusive` gives `endMs = Long.MAX_VALUE` (no bound, so every later instant, a future-dated expense included, is inside) and a last date before the first an empty window. `SpendingQueries.spendingBetween(window): List<LedgerEntry.Single>` (slice D D2a, BD3) is the read budgets count: the **live EXPENSE** transactions in the half-open window, each with **all its live lines** (a removed line is never read), newest first (a tie by the transaction id ascending), income, both transfer legs and a **purchase converted to an EMI** (`neutralisedByLoanId` set, slice F F3b) never, and **never capped** (no `MAX_SEARCH_RESULTS`: spend must not be silently cut). It is its own one-method interface so core tests need no seven-method fake of `TransactionQueries`; `RoomTransactionQueries` implements both. `LedgerEntries.fold` and `Totals.of` are the pure steps `app` calls on the rows it read. `AuditQueries.forTransaction(id)` is the history of one transaction, and `AuditQueries.forBudget(id)` (slice D D4e) the history of one budget: its own `budget` entries and those of **every one of its `budget_revision` rows** (found through the revision's `budget_id`, so a **deleted** budget's history is complete), oldest first with ties broken by the entry id, never another budget's or another kind of record's that shares an id, empty for an unknown id. `AuditQueries.forLoan(id)` (slice F F6d) is the history of one loan: its own entries (entity type `loan`; a loan has no audited child records, and an EMI is a transaction with its own history) in `(at, id)` order, a **deleted** loan's rows still returned, never another loan's or another kind of record's that shares an id, empty for an unknown id; it is the existing generic `forEntity("loan", id)` under the sibling name. `AuditQueries.forGoal(id)` (slice G G5d) is the history of one goal: its own entries (entity type `goal`; a contribution is a link on a transaction, so it reads in that transaction's history) in `(at, id)` order, a **deleted** goal's rows still returned, never another goal's or another kind of record's that shares the id, empty for an unknown id. `AuditQueries.forRecurringRule(id)` (slice E E4e) is the history of one recurring rule: its own `recurring_rule` entries and those of **each of its `recurring_occurrence` rows** (found through the occurrence's `rule_id`; occurrences are never deleted, so a **deleted** rule's history is complete), oldest first with ties broken by the entry id, never another rule's or another kind of record's that shares an id, empty for an unknown id. `RecordNames` (C5a; F7a adds `loan(id)` over a fourth repository, the loan's name else its lender, live, closed or deleted, null for an unknown id) is the name of an account, category, tag or loan by id **whatever its state** (live, archived or deleted; null only for an id never stored), over the three repositories' `get`: the audit history names what a transaction once pointed at, and the lists (live and archived only) cannot. See *Reads* in Behaviours `RecordNames` names an account, category, tag, loan or goal by id whatever its state, for the audit history; `goal(id)` (G6b) is the goal's name, archived and deleted goals included, null for one never stored. |
| `FirstRunService` | `setup` | `initialise(userName, deviceLabel)`: the identity (`IdentityService.initialise`) **and** `CategoryService.seedDefaults()` in one transaction. A plain coordinating class; `IdentityService` stays unaware of categories because the writer needs the identity service (a construction cycle otherwise) |
| `AnchoredDates` | `time` | a pure, zone-free `object` (slice E, ED3; plan E1a) for month arithmetic on calendar dates: `monthsFrom(anchor, months: Long, day: Int = anchor.dayOfMonth): LocalDate` and `monthsBetween(anchor, date): Long`. A date is **always computed from the anchor, never chained** from the previous result, with day = `min(day, lengthOfMonth)` (`day` defaults to the anchor's own day; a schedule whose first date was clamped passes its real day, F5c, and a `day` outside 1..31 throws `IllegalArgumentException`): 31 Jan, 28 Feb (29 in a leap year), 31 Mar; 29 Feb gives 28 Feb in a common year and 29 Feb in the next leap year. `monthsBetween` counts calendar months by year-month and **ignores the days** (negative going back). Two consumers: `PeriodCalculator` in `:core:budget` (MONTHLY step 1, YEARLY step 12) and, from E1b, the recurring occurrence engine. It lives here because CLAUDE.md §3.4 promotes a helper on its second consumer, both already depend on `:core:ledger`, and `TimeWindow.ofDates` is the precedent for a calendar helper in this module |
| `LoanService`, `Loan`, `LoanDraft`, `LoanEdit`, `LoanRepository`, `LoanProgress`, `LoanLimits` | `loan` | loans (PRD LN-1, slice F, F1; core only, no screens yet): `create(draft)`, `edit(id, edit)`, `close(id, today)`, `reopen(id)`, `delete(id)`, `restore(id)`, `get(id)` (seven functions). Every write is one `AuditedWriter` call, so the service takes `(writer, loans, ids)` and no `TransactionRunner`. **The app calls `LoanScheduleService` (`:core:recurring`, `recurring/loan`, F5a), never `LoanService`, for a loan's lifecycle**, so the EMI schedule stays in step. `Loan` holds lender, optional name, optional account fragment (four digits, sensitive), `emiAmount`, `firstEmiDate`, optional `tenureMonths`, `emisBeforeTracking`, optional `principal` and `interestRateBps` (0 is a no-cost EMI), and `closedOn`; its `init` fails closed on a bad combination with a fixed message. `LoanDraft` and `LoanEdit` are untrusted until validated (refusals reuse `InvalidRange`, `AmountNotPositive`, `AmountTooLarge` and the name errors; no new `LedgerError`); `LoanEdit` has no first EMI date and no EMIs paid before tracking (fixed at creation), and a tenure must stay above the EMIs paid before tracking. A loan is closed (`closedOn`), never archived; close and reopen are audited UPDATEs of `closed_on`, and editing a closed loan keeps it closed. `LoanRepository` is `EntityRepository<Loan, LoanId>` plus `allLive()` (F2: every non-tombstoned loan, closed ones included, in no particular order; the reads that list loans sort and split). `LoanProgress.of(loan, emis)` is a pure, derived reading (nothing stored, INT-6): paid and left counts, `paidInApp`, `leftToPay` (EMI x left), `lastEmiDate` (via `AnchoredDates`), `progressBps`, `allPaid`; with no tenure the tenure-based parts are null. An itemised EMI counts its whole amount, and the caller passes the live linked expenses. |
| `LoanOverview(runner, loans, transactions)`, `LoanLists`, `LoanSummary`, `LoanDetail` | `loan` | the loan **reads** (F4, plan FD8; core only, no screens yet; `AppServices.loanOverview`): each is one `runner.inTransaction` and writes nothing. `lists(): LoanLists(open, closed)` holds a `LoanSummary(loan, progress)` per live loan, each section ordered by `Validation.nameKey(displayName)` (name, else lender; case ignored) then loan id; a deleted loan is on neither. `detail(id): LoanDetail?` is null for an unknown or deleted loan (a closed one has a detail) and otherwise holds `loan`, `progress`, `emis` (the newest `LoanLimits.DETAIL_ROWS` = 24 live EMIs, newest payment first, equal moments by transaction id ascending), `emiCount` (all live EMIs, so the screen can say "and n earlier") and `converted` (the live purchases converted into the loan, same order). Both read `TransactionRepository.linkedToLoan` and split by column: **progress counts all live EMIs (`loanId == id`), not just the 24 listed, and never the converted purchase**; nothing is stored (INT-6), so a deleted EMI drops out and a restored one returns. `lists` reads each loan's links in turn (one query per loan; a household has a handful). |
| `LoanLinks(writer, transactions, loans)` | `loan` | the **only writer** of a transaction's two loan-link fields (F3a, plan FD5; core's catch-up and, from F7a, the transaction detail call it): `linkEmi(transactionId, loanId, source = MANUAL)` (the expense is an EMI of the loan), `markConverted(transactionId, loanId)` (the purchase was converted into the loan's EMIs; a goal contribution is refused with `GoalLinked`, checked after the EMI check) and `unlink(transactionId)` (clears either). Each is one audited UPDATE of the transaction through `AuditedWriter.update` that copies only `loanId` / `neutralisedByLoanId`, so amount, lines and payment facts are untouched and the sum invariant is not in play. Every check runs inside that one writer transaction, so the class takes **no `TransactionRunner`**. Checks, in order: the transaction is live (`NotFound` / `Deleted` from the writer); a transfer leg is `IsTransfer`; an income is `NotLinkable`; the loan is live (`NotFound` / `Deleted("loan")`; a **closed** loan is linkable, for an EMI recorded late); the opposite link (`linkEmi` on a converted purchase, `markConverted` on an EMI) is `LoanLinked`; then, for `markConverted`, a goal contribution is `GoalLinked` (`linkEmi` accepts one). The same link again is a no-op (nothing written, no audit entry); a link to another loan moves it in one UPDATE; `unlink` of an unlinked transaction is a no-op and works even when the loan is deleted. `source` exists so catch-up can audit an unattended link as `RECURRING`: only `:core:recurring` passes anything but MANUAL. **The edit guard** (`TransactionService.edit`): an expense with a link keeps both link fields through edit, delete and restore, and cannot be edited into an income (`LedgerError.LoanLinked`, nothing written; without the guard the copy would fail in `LedgerTransaction.init` with an `IllegalArgumentException`). `TransactionRepository.linkedToLoan(id)` reads the **live** transactions with `loan_id` or `neutralised_by_loan_id` equal to the loan, whatever the loan's state, in no defined order (callers sort), each with `budgetIds` filled. `emiCount(loanId): Int` (F6c) is its one read: the live EMIs linked by `loan_id` (the count `LoanProgress.of` uses; a converted purchase, a deleted EMI and another loan's EMI are not counted), which `LoanScheduleService.addSchedule` uses to start a late schedule after them. New errors `LoanLinked` ("Unlink it from its loan first") and `NotLinkable` ("Only an expense can be linked to a loan"); both name nothing and are form-level in the app. `GoalLinked` ("Remove it from its goal first", G3) also names nothing; the app maps it form-level with no string yet. |
| `GoalService(runner, writer, goals, ids)`, `Goal`, `GoalDraft`, `GoalEdit`, `GoalRepository` | `goal` | an amount being saved towards (slice G, G1): `create(draft)`, `edit(id, edit)`, `archive(id)`, `unarchive(id)`, `delete(id)`, `restore(id)`, `get(id)` (archived included; null for unknown or deleted). **Name rule:** trimmed, 1 to 100 characters, unique among goals that are not deleted (**archived ones included**) by `nameKey`; a goal may keep or re-case its own; a deleted goal frees its name, so `restore` checks again; the check and the write share one transaction. **Fields:** `targetAmount` positive up to `MAX_AMOUNT`; `targetDate` optional, years 1 to 9999, past allowed; `savedBeforeTracking` 0 to `MAX_AMOUNT`, editable, may exceed the target. `GoalEdit` gives every field (no defaults). A refused call writes no row and no audit; every write is audited and an unchanged one writes nothing. No call touches a linked transaction. `GoalRepository.allLive()` is every goal that is not deleted, **archived included, in no order** |
| `GoalLinks(runner, writer, transactions, goals)` | `goal` | the **only writer** of `goal_id` (G3; `AppServices.goalLinks`; `app`'s transaction detail calls it, G6b): `link(transactionId, goalId)` and `unlink(transactionId)`, each returning **the row that holds the link** (for a transfer, given either leg's id, the live incoming leg). One audited UPDATE of that field alone, in one transaction with the checks. `link` checks in order: the transaction is live (`NotFound` / `Deleted`), it is not a converted purchase (`LoanLinked`), the goal is live and not archived (`NotFound` / `Deleted` / `Archived("goal")`, even when already linked to it). An EMI is accepted. One goal per transaction: the same goal again writes nothing, another goal moves the link. `unlink` of an unlinked transaction is a no-op and does not read the goal, so it works for a deleted or archived goal. A transfer with either leg deleted is `Deleted`, for `link` and `unlink`, whichever leg is given; a group that is not one OUT and one IN leg fails closed (`IllegalStateException`). A refused call writes no row and no audit entry. |
| `GoalProgress.of(goal, contributions, today)` | `goal` | pure; nothing is stored (INT-6). It **counts exactly what it is given**: the caller passes the goal's **live** linked transactions (`TransactionRepository.linkedToGoal`; `GoalLinks` is what links). Each adds its whole amount, whatever its type. `savedVerified` is the amount saved before tracking plus VERIFIED, `savedUnverified` the UNVERIFIED, `saved` their sum (overflow throws), `left` never below 0, `reached` counts unverified money. `verifiedBps` is the verified share of the target, floored and capped at 10,000; `unverifiedBps` is **the share of `saved` minus `verifiedBps`**, so the two never pass the whole. With a target date on or after `today` and not reached: `monthsLeft` counts this month and `perMonth` is `left / monthsLeft` rounded **up** to a paisa; otherwise both null. `targetPassed`: the date is before `today` and not reached |
| `GoalOverview(runner, goals, transactions)`, `GoalLists`, `GoalSummary`, `GoalDetail` | `goal` | the goal reads (G4; `AppServices.goalOverview`; `app`'s Goals list calls `lists` and its goal detail `detail`). Each call is **one transaction** and **writes nothing**. `lists(today)` returns a `GoalLists` of `active` and `archived` `GoalSummary` (a goal and its `GoalProgress`), each section ordered by `Validation.nameKey` of the name, then id; deleted goals are excluded. `detail(id, today)` returns a `GoalDetail`, for an archived goal too, or null for an unknown or deleted one: `contributions` is the newest `GoalLimits.DETAIL_ROWS` (24) by `occurredAt` descending, then transaction id ascending, while `progress` and `contributionCount` are over **all** of them. A transfer appears once, as its incoming leg. Both throw `ArithmeticException` if a goal's sum does not fit a `Long`. |

### Test fixtures (`java-test-fixtures`, shared by `budget`, `recurring`, ...)

Consume with `testImplementation(testFixtures(project(":core:ledger")))`. Package
`dev.imagh.pft.ledger.fakes` and `...matchers`:

| Fixture | Use |
|---|---|
| `InMemoryLedgerStore` | The fake `TransactionRunner` and home of every fake table. `inTransaction` snapshots all stores when the outermost block starts and **restores them if any block at any depth throws**, even when an outer block swallows it, so atomicity is testable in core. `newStore(idOf)` registers a new table |
| `InMemoryEntityStore<T, Id>` | A keyed, insertion-ordered table with primary-key behaviour (duplicate insert and missing update fail) |
| `InMemoryEntityRepository<T, Id>` | `EntityRepository` over a store; extend it with an entity's own queries (`protected val rows`) |
| `InMemoryAuditLog`, `InMemoryIdentityRepository`, `InMemoryAppSettingsRepository` | the fakes for this module's boundaries |
| `InMemoryAccountRepository` | `AccountRepository` over `InMemoryEntityRepository` (adds `allLive()`, which returns rows newest first on purpose, so no test depends on an order the contract does not promise); `all()` returns every row, tombstones included, in insertion order |
| `InMemoryCategoryRepository` | `CategoryRepository` over `InMemoryEntityRepository` (adds `allLive()`, newest first on purpose, and `bySystemKey`) |
| `InMemoryLoanRepository` | `LoanRepository` over `InMemoryEntityRepository` (the generic fake; F2 adds `allLive()`, the live rows in no order); wired into `LedgerTestKit` as `loanRepository` and `loans` (a `LoanService`) |
| `InMemoryGoalRepository` | `GoalRepository` over `InMemoryEntityRepository` (adds `allLive()`: archived included, deleted not, newest first on purpose); wired into `LedgerTestKit` as `goalRepository` and `goals` |
| `InMemoryTagRepository` | `TagRepository` over `InMemoryEntityRepository` (adds `allLive()`, newest first on purpose) |
| `InMemorySpendingQueries(transactions, lines)` | `SpendingQueries` over the two transaction fakes, matching the Room read exactly (live expenses, half-open window in epoch ms, newest first with the id ascending as the tie-break, live lines by position, uncapped); tested by `InMemorySpendingQueriesTest` |
| `InMemoryAssignableBudgets` | `AssignableBudgets` over a table the test fills with `declare(id, State)` (`ASSIGNABLE`, `ARCHIVED`, `DELETED`, `AUTO`); an id never declared is unknown. It checks ids in the order given, as the real check does. Wired into `LedgerTestKit` as `assignableBudgets` |
| `InMemoryTransactionRepository`, `InMemoryTransactionLineRepository` | the transaction stores over `InMemoryEntityRepository`; `liveLinesOf`, `legsOfGroup`, `linkedToLoan` (F3a) and `linkedToGoal` (G3) return newest first on purpose; the line store joins to the transaction store for the in-use queries, as the SQL does |
| `LedgerTestKit` | the whole graph wired over the fakes (`goalLinks` and `goalOverview` included): `store`, `clock`, `ids`, `identity`, `settings`, `writer`, `accountRepository`, `accounts` (an `AccountService`), `categoryRepository`, `categories` (a `CategoryService`), `tagRepository`, `tags` (a `TagService`), `transactionRepository`, `transactionLineRepository`, `transactions` (a `TransactionService`), `transfers` (a `TransferService`), `loanLinks` (a `LoanLinks`, F3a), `loanOverview` (a `LoanOverview`, F4), `goalRepository`, `goals` (a `GoalService`), `firstRun` (a `FirstRunService`), `initialise()` (identity only, no defaults); `writerWith(log)` / `identityServiceWith(log)` inject a failing audit log |
| `TestClock` | a hand-moved `java.time.Clock` |
| `AuditFieldsCheck`, `shouldHaveCompleteAuditFields()` | Asserts an entity's `auditFields()` is complete (see above); `InMemoryEntityRepository` runs it on every write, with no opt-out |
| `shouldHaveAudited` / `shouldNotHaveAudited` | Kotest matchers over an audit trail: `kit.store.auditLog.entries.shouldHaveAudited("account", id, AuditAction.CREATE, userId = ...)` |

### How an entity step composes the blocks

```kotlin
data class Account(override val meta: EntityMeta<AccountId>, val name: String) :
    LedgerEntity<AccountId, Account> {
    override val auditType = "account"
    override fun auditFields() = mapOf("name" to name)   // list EVERY persisted business field
    override fun withMeta(meta: EntityMeta<AccountId>) = copy(meta = meta)
}

// in AccountService: only the account's own rules
val name = Validation.requireName(cmd.name, LedgerLimits.MAX_NAME_LENGTH)
writer.create(accounts, AccountId(ids.next())) { Account(it, name) }
```

### Behaviours worth knowing

- **A converted purchase is in no total, no budget and no balance** (slice F3b, FD6). A purchase converted into an EMI
  loan (`neutralisedByLoanId != null`) is left out by exactly three reads, because the card issuer reverses it and bills
  the EMIs instead: `Totals.of` (Home hero, the Transactions month banner, each day's net, with or without a line filter),
  `SpendingQueries.spendingBetween` (so every budget, AUTO and MANUAL, and the budget detail's entry list) and
  `TransactionQueryDao.directionTotals` in `app` (account balances). It stays in the month list, search, Recent and its
  detail. An EMI (`loanId != null`) counts everywhere as an ordinary expense. Unlinking restores every read. Each of the
  three KDocs names the other two: a new exclusion in a ledger read means changing all three together.
  **`SpendingQueries` contract change:** `spendingBetween` no longer returns a converted purchase (with or without
  lines); `InMemorySpendingQueries` matches it.
- **Audit trail:** every create, edit, delete, restore, archive and setting change appends an
  `AuditEntry` in the **same transaction** as the change. `changes` is `field -> (old, new)` as
  text. CREATE has null olds, DELETE a snapshot with null news, RESTORE the fields with null
  olds, ARCHIVE `archived_at: null -> <ISO instant>`, UNARCHIVE the reverse.
- **`auditFields()` must be complete.** The diff reads `auditFields()`, so **every persisted
  business field must be listed there, under its snake_case name** (`openingBalance` ->
  `opening_balance`), and nothing else. It is enforced twice:
  - *In tests:* `InMemoryEntityRepository` runs `AuditFieldsCheck` on every insert and update, with
    no opt-out. It uses plain Java reflection over the entity's `declaredFields`; names must match
    both ways, and the audited value must equal the field's value for text, whole numbers,
    booleans, enums, dates, `Paise` and ids. A misspelt or missing key fails any service test that
    writes the entity. It also fails if the repository's `entityType` differs from the entity's
    `auditType`.
  - *At runtime:* `AuditedWriter.update` throws `IllegalStateException` (nothing written) when the
    entity changed but no listed field did.

  Rules that follow from how the check works:
  - **Reserved names.** `meta`, `auditType` and `auditId` are exempt, so they cannot be business
    properties of an entity.
  - **Final data classes only.** Only the concrete class's `declaredFields` are read, so an entity
    must be a final data class. A delegated or lazy property (`by lazy`) creates a hidden field and
    is flagged.
  - **No non-persisted fields.** Derive such a value in a getter (`val x get() = ...`), which has
    no backing field. If a field ever needs redacted auditing, add a per-field exemption to the
    check (named, reviewed, documented here); never an opt-out for a whole entity or repository.
  - **Collections and composite values are checked by name only.** Flatten them to text in
    `auditFields()` (for example the sorted tag ids joined with `,`).
  - **Call the matcher in each entity's own test**, on a fully populated instance (every optional
    field set): `entity.shouldHaveCompleteAuditFields()`. A fake write only checks the instance it
    is given, and a null field is trivially consistent.
  - Typed ids and `Paise` need nothing special.
- **Accounts** (`AccountService`): the name is trimmed and 1 to 100 characters; names need not be
  unique. The opening balance is a **signed** `Paise` bounded by `LedgerLimits.MAX_AMOUNT` either
  way (`requireBalance`), so an overdrawn account or a card with money owed is representable; which
  sign the UI asks for by type is the UI's choice, core does not tie them. The last four digits are
  null when blank, otherwise exactly four ASCII `0-9` (not `Char.isDigit()`, which accepts other
  scripts' digits), else `InvalidMaskedIdentifier`. The issuer is optional (blank -> null, same 100
  limit). The currency is always INR and is not on the model: the persistence layer writes it and
  refuses anything else. There is no stored balance (INT-6). All checks run before anything is
  written, so a refused call leaves no row and no audit entry. `edit` audits only the changed
  fields, and an identical edit writes nothing. Archive and delete are idempotent. `delete` is refused
  with `InUse("account")` while a **live transaction** is on the account (archived or not; a transfer
  leg counts; a deleted transaction does not), and the check and the delete run in one
  `runner.inTransaction`, so a transaction saved meanwhile cannot slip between them (C1d, D4).
- **Categories** (`CategoryService`, plan D5-D7, D10). Two levels only, and a sub-category has the
  kind of its parent:
  - *Hierarchy.* A sub-category's parent must exist, be live (`NotFound` / `Deleted` / `Archived`),
    be top-level (`DepthExceeded`) and have the same kind (`KindMismatch`).
  - *Kind and parent are fixed at creation.* `edit` takes name, colour and icon only (the icon can be
    cleared). To "move" a category, delete and re-create it.
  - *Names* are trimmed, 1 to 100 characters and unique among the live siblings (same parent and
    kind), compared by `trim()` then `lowercase(Locale.ROOT)` (Unicode-aware, unlike SQLite
    `NOCASE`): `DuplicateName("category")`, which carries the kind of record and never the name.
    Archived siblings count, deleted ones do not. The check and the write run in one transaction;
    renaming a category to a case variant of its own name is allowed; `restore` re-checks and
    refuses a clash.
  - *Icons.* `create` and `edit` refuse an icon outside the grammar with `InvalidIcon`, so an invalid
    icon can never be stored. Grammar: a symbol key is `[a-z0-9_]{1,40}`; an emoji is 1 to 16
    UTF-16 units of well-formed text with no whitespace, control or invisible format characters
    (zero-width space, bidi overrides), except the zero-width joiner and tag characters. Whether a
    symbol key exists in the app's registry and whether an emoji renders are the app's checks.
    `CategoryIcon.parse` bounds the length before it copies or scans, and never throws.
  - *Order.* A new category goes last among its live siblings (`max + 1`, or 0). `reorder` takes
    the full order and requires it to be exactly the live siblings of that parent and kind
    (archived ones included, each once), else `InvalidOrder` and nothing is written. It hands the
    siblings' **existing `sort_order` values out again in the new order**, so a category that keeps
    its place keeps its value and writes nothing, even when a deleted sibling left a gap; each
    moved one gets an audited UPDATE, all in one transaction. **Ties are broken by the reorder:** two
    siblings can hold the same value (a deleted category restored after a new one took its place;
    M2 sync), so the values handed out are made strictly increasing (a tied value moves up to one
    past the one before it), which leaves every non-tied value, gaps included, where it was.
  - *Archive hides.* `pickable(kind)` returns the categories to offer: not archived, and not under an
    archived parent. **Depth-first order:** each top-level category in `sort_order`, immediately
    followed by its own pickable children in `sort_order`; ties are broken by id, so the order never
    depends on what the repository returned. Unarchiving a parent brings its non-archived children
    back. Archive does not touch the children's own state.
  - *Lists (B4a).* `lists(kind)` returns what a list screen shows: `CategoryLists(active, archived)`,
    each depth-first (every top-level category in `sort_order`, then its own children). A category is in
    `archived` when it is archived or its parent is (both are hidden from pickers); nothing deleted is in
    either. `CategoryLists.siblingsOf(parentId)` gives the live categories under one parent from both
    lists in display order (`sort_order`, then id): exactly the set `reorder` needs, archived ones
    included, so a caller can swap two neighbours without knowing the tie-break.
  - *Delete and restore.* Delete is a tombstone, refused with `HasChildren` while the category has
    live children (archived ones count; there is no cascade). `restore` of a sub-category whose
    parent is deleted gives `Deleted("category")`. Delete is also refused with `InUse("category")`
    while a **live line of a live transaction** uses the category (C1d, D4); archive it instead. A
    deleted transaction keeps its lines as they were, so the check joins to the transaction.
  - *System category.* `LOAN_EMI` (`systemKey != null`) can be renamed, recoloured and re-iconed but
    `archive` and `delete` give `SystemCategoryProtected`, nothing written.
  - *Audit.* `auditFields()` uses the column names (`parent_id`, `kind`, `name`, `colour`,
    `icon_key`, `sort_order`, `system_key`); the model property for the icon is named `iconKey` for
    that reason (`AuditFieldsCheck` matches property and key names). Enums, `colour` included, are
    audited by enum name (`CORAL`); the icon by `toStored()`.
- **Tags** (`TagService`, plan D10): a tag is a name (trimmed, 1 to 100 characters) and nothing else.
  - *Names* are unique among the **live** tags, compared by `Validation.nameKey` (`trim()` then
    `lowercase(Locale.ROOT)`, the same function categories use for their siblings):
    `DuplicateName("tag")`, which carries the kind of record and never the name. Archived tags
    count (an archived "Travel" still blocks "travel"); deleted ones do not. The check and the write
    run in one transaction (`create`, and `edit` inside the writer's); renaming a tag to a case
    variant of its own name is allowed; `restore` re-checks and refuses a clash, leaving the tag
    deleted. There is no database index behind this (Room cannot declare a partial or `NOCASE`
    unique index), so this rule is the only guard.
  - *Lifecycle.* Archive hides a tag from `pickable()` but keeps it in `lists().archived`; delete is a
    tombstone, `restore` undoes it, and each call is idempotent and audited. Delete is refused with
    `InUse("tag")` while a live line of a live transaction carries the tag (C1d, D4); archive it
    instead, which keeps it on the lines that have it.
  - *Lists.* `lists()` and `pickable()` sort by `nameKey`, then by id, so tags that compare equal (two
    devices' tags after a sync, a restore that raced a create) never swap places with the repository's
    order. `auditFields()` is `name`.
- **Transactions** (`TransactionService`, slice C D2/D3, IT §3.1 to §3.3).
  - *The sum invariant* (hardcoded, CLAUDE.md §3.8): every live transaction has at least one live
    line, and its live lines' amounts add up **exactly** to its amount. `ledger_transaction` holds no
    category and no tags; they live on `transaction_line`. `TransactionService` and `TransferService` are the only writers of
    both (through `TransactionLines`), and every create and edit passes `Breakdown.of` before anything is written: 1 to 50 lines
    (`TooManyLines(50)`), each amount positive and within the limit, notes trimmed and at most 200
    characters (`NameTooLong(200)`), no line id twice (`DuplicateLine`), and the exact sum with
    `Paise.plus` (`BreakdownMismatch`, also for an empty list). The transaction's own amount is
    checked first, so a bad amount is reported as such and not as a mismatch.
  - *Manual entries* are `MANUAL` and `VERIFIED` (L-6); `direction` follows the type (expense OUT,
    income IN). Title, description and bank reference are optional: trimmed, blank stored as null,
    at most 200, 2000 and 64 characters. A `TRANSFER` draft, or an edit of a stored transfer leg, is
    refused with `IsTransfer` (a transfer is created and edited with `TransferService`), and so is
    `markVerified` on a leg. `delete` and `restore` of a leg act on both legs (see *Transfers* below).
  - *References are checked only where they change* (IT §3.3 rule 3): the account and a line's
    category must be live when set or changed, an added tag must be live; what a transaction keeps
    may have been archived since, so editing an old transaction's title never fails. The category's
    kind must match the type **always** (`KindMismatch`), so expense ↔ income works only with a
    matching category. A refused call writes no row and no audit entry (the transaction and its lines are
    written in one `runner.inTransaction`).
  - *Several lines, reconciled (C1b; IT §3.3 rules 4 to 8).* `create` and `edit` take 1 to 50 lines
    (`TransactionLines`). On **create** every line is new (a draft line must name no id,
    `NotFound("transaction_line")`) and gets the id `NameBasedId.of("transaction-line", txnId,
    position)` for position 1..n, so the same transaction derives the same lines on every device.
    On **edit** the drafts are matched to the live lines **by id**: a draft with the id of a live line
    of this transaction updates it (a change-free one writes nothing), a draft with no id adds a line
    (a random time-ordered `Uuid7`), and a live line no draft names is tombstoned (audited DELETE; its
    row stays, so its id can never be used again). **Positions are renumbered 1..n in draft order**,
    so a reordering changes only the `position` fields. A draft id that is another transaction's
    line, a tombstoned line or unknown is `NotFound("transaction_line")`: a line can never be
    re-parented or brought back through a draft. References are checked as above on every line: the
    kind always, liveness only for a new line, a changed category or an added tag. Itemising changes
    lines only: the payment facts of an auto-captured transaction (`amount`, `account_id`,
    `occurred_at`, `bank_ref`, `source_message_id`, `source`, `state`) are untouched and no
    `ledger_transaction` entry is written. Changing the amount needs lines that add up to the new
    amount in the same edit (`BreakdownMismatch` otherwise).
  - *Defence in depth.* Before `create` or `edit` returns, `TransactionLines` reads the live lines
    back; if they do not add up to the amount it throws `IllegalStateException` (fixed text, no
    amounts), which rolls back the whole `runner.inTransaction`: the transaction, its lines and the
    audit entries. `Breakdown` has already checked the drafts, so this only fires on a bug in the
    reconciliation or a store that misbehaves; since the sum must match exactly, tests inject a store that
    drops an insert and one that stores an extra line.
  - *Edit* audits only the changed fields of each row and keeps the state, source and message facts;
    a no-op edit writes nothing. *Delete and restore* act on the transaction row only: its lines stay,
    hidden with it, so restore brings back exactly the lines it had. Because the in-use check counts
    live transactions only, a deleted one may point at something deleted since, so `restore` first
    checks that its account, and the category and tags of its **live** lines, are not deleted
    (`Deleted("account" | "category" | "tag")`, nothing written; archived ones are fine, like a
    sub-category restored under a deleted parent). `get` reads the transaction and
    its lines in one `runner.inTransaction`. `markVerified` audits
    `state: UNVERIFIED -> VERIFIED`; on a verified one it is a no-op.
  - *Budget assignments* (D3b, plan BD16). `LedgerTransaction.budgetIds: Set<BudgetId>` (empty by default)
    hangs off the **transaction**, not its lines: a budget that counts by assignment (MANUAL) takes the whole
    amount. It is audited on the transaction as one key, `budget_ids` (the ids sorted as text and joined with
    `,`, null when none, like a line's `tag_ids`), so an assignment change is a transaction UPDATE and shows in
    its history. `TransactionDraft.budgetIds: Set<BudgetId>? = null` is the input, with **null meaning "leave as
    stored"** (none on create): a caller that knows nothing of budgets (the transfer service, M1b capture,
    recurring) can never clear assignments by omission, while an empty set clears them and the transaction form
    always passes the full set. The rules are `TransactionLines.requireBudgets`, checked before anything is
    written (a refusal leaves no row and no audit entry), on the **resulting** set (the draft's, or the stored
    one when null): a non-empty set only on an expense (`NotAssignable` for an income, a change of type to
    income included; an edit to income that passes an empty set is fine); at most
    `LedgerLimits.MAX_BUDGETS_PER_TRANSACTION = 20` (`InvalidRange`, checked before the port); and only the
    **added** ids (sorted, so the reported refusal never depends on a set's order) go to the port
    `AssignableBudgets.requireAssignable(ids)`: unknown `NotFound("budget")`, deleted `Deleted("budget")`,
    archived `Archived("budget")`, a budget that counts by scope `NotAssignable`. A budget archived or deleted
    after it was assigned stays assigned. There is **no date check in core** (the form offers only budgets whose
    period contains the date). Delete and restore leave `budgetIds` as they are and do not consult the budgets;
    `TransferService` writes legs with none. `AssignableBudgets` is a one-method port that inverts a module
    dependency: `:core:ledger` must not depend on `:core:budget`, yet the save must refuse a bad budget inside
    its own atomic, audited write; `:core:budget`'s `BudgetAssignmentCheck` implements it. `NotAssignable`'s
    message names no budget.
  - *Recurring entry points* (E2a; slice E plan ED6, ED7). `TransactionService.createRecurring(id, draft,
    confirmed)` and `TransferService.createRecurring(groupId, draft, confirmed)` generate an expense or
    income, or a transfer, from a recurring rule. **Only `:core:recurring` calls them**; they are not a
    general create-with-source (M1b generalises when SMS and email captures arrive). The id is the
    caller's, so a retry of the same rule and due date cannot add a second row. They run the same
    validation and reference checks as `create`, and `source` is always `RECURRING`:

    | `confirmed` | `state` | `source` | audit source (transaction **and each line**) |
    |---|---|---|---|
    | false | `UNVERIFIED` | `RECURRING` | `RECURRING` |
    | true | `VERIFIED` | `RECURRING` | `MANUAL` (the user confirmed it) |

    Refused with no row and no audit entry: non-null `budgetIds`, an empty set included
    (`NotAssignable`; a generated transaction joins no MANUAL budget); an `id` that already exists (the
    existing row is untouched); a blank `groupId`. The deterministic ids (ED6) are
    `NameBasedId.of("recurring-transaction", ruleId, dueDate)` for the transaction with its lines
    `("transaction-line", id, n)`, and `("recurring-transfer", ruleId, dueDate)` for the group with legs
    `("recurring-transfer-leg", groupId, "OUT"|"IN")`; `RecurringRuleId` and `OccurrenceId` are the typed
    ids. The state, source and audit source travel as the internal `Provenance` value into each service's
    private `write`. `LedgerError.AlreadyHandled` ("This date has already been handled") is for a confirm
    after a skip or a skip after a confirm; repeating the same action is a no-op. It is raised by
    `:core:recurring`, not by these two functions.
  - *Transfers* (C2; IT §3.3 rule 2, PRD L-5). `TransferService` writes money moved between two of the
    user's accounts as **two linked transactions**: an OUT leg on the source and an IN leg on the target,
    both `type = TRANSFER`, sharing a `transfer_group_id` (a `Uuid7`), with the same amount, time, title
    and description, `MANUAL` and `VERIFIED`. A card bill payment is a transfer from a bank account to a
    credit card. Each leg has **exactly one line**, uncategorised, carrying the whole amount and the
    transfer's tags (the same on both); a category, or other than one line, is
    `TransferCannotBeItemised` (the rule is in `TransactionLines`, so it holds on create and reconcile).
    The same account on both sides is `SameAccount`; the amount, texts, accounts and tags are checked as
    for any transaction. *Create* gives four CREATE entries (two transactions, two lines). *Edit*
    (`edit(groupId, draft)`) updates both legs and both lines (same line ids, same group, same
    directions), keeps the line-sum invariant on each, audits only what changed, and refuses a deleted
    transfer with `Deleted` as an edit of a deleted transaction does; a group that is not exactly one OUT
    and one IN leg, or a leg without exactly one live line, fails closed with `IllegalStateException`.
    **Every write of a pair is one transaction**: both legs, both lines and every audit entry, or nothing.
    `TransactionService.delete` and `restore` find the other leg by `transfer_group_id` and act on both in
    one `runner.inTransaction` (a DELETE or RESTORE entry for each leg; lines stay); a restore runs the
    in-use checks for both legs, so a deleted account on either side refuses the whole restore. A
    transfer leg with no group id is refused with `IsTransfer` (its other leg cannot be found; fail
    closed). `TransactionService.edit` and `markVerified` on a leg stay `IsTransfer`; verifying a transfer
    is revisited with the M1b captures (a manual transfer is verified when made). Totals (never) and
    balances (always) treat a transfer as the *Reads* entry below says.
  - *Reads* (C3a; plan D5; decisions recorded by the owner on 2026-11-26). `TransactionQueries` reads
    **live rows only**: a tombstoned transaction or line is excluded everywhere (entries, lines, totals,
    balances, category and tag matching). The exceptions are the history reads: `AuditQueries.forTransaction` includes the entries of
    removed lines, `AuditQueries.forBudget` those of a deleted budget, `AuditQueries.forRecurringRule` those of a deleted rule, `AuditQueries.forLoan` those of a deleted loan, and `AuditQueries.forGoal` those of a deleted goal.
    1. *Filter semantics.* Values inside one dimension are **OR** (any of these accounts, any of these
       tags); dimensions are **AND**. Account, amount (inclusive, on the transaction's own amount), state,
       type and date are **transaction-level**. Category and tag are **line-level**: a transaction matches
       when **one live line** satisfies the category filter *and* the tag filter together (the same line;
       a category on one line and the tag on another does not match). A parent category stands for itself
       and its children (`categoryScope`, one step, archived children included).
    2. *Lines.* `LedgerEntry.Single.lines` holds **all live lines** of the transaction, by position then
       id, not only the matching ones; only `Totals` use the matching lines.
    3. *Order and the cap.* By default newest `occurred_at` first (C3c adds a sort, item 9), then the transfer group id (the id for any other
       row), then the id, so the order is total and the two legs of a transfer, which share one
       `occurred_at`, stay adjacent. The cap applies to **entries after folding** and never cuts a pair:
       the query fetches `SearchPage.FETCH_ROWS = 2 * (MAX_SEARCH_RESULTS + 1)` rows, so the first
       `MAX_SEARCH_RESULTS + 1` entries are whole (an entry is at most two rows), folds them, and returns the
       first `MAX_SEARCH_RESULTS` (`SearchPage.capped`, pure core); the pair adjacency this relies on holds
       because both legs share one `occurred_at` (`TransferService` writes them from one draft) and the order
       then keeps the group together; `truncated` is true only
       when more entries existed (exactly 500 is not truncated; a pair as the 500th entry is one entry
       though two rows). A month has no cap.
    4. *Balances.* Opening balance + sum of IN - sum of OUT over live **transaction amounts** (never
       lines, so itemising changes nothing), for every live account (archived included). Transfer legs
       count, since they move money between accounts. A credit card goes negative with spend. The rule is
       the pure `AccountBalances.of(accounts, movements)` over `AccountMovement(accountId, direction, total)`
       (so `app` only fetches the sums): a direction that is neither IN nor OUT is an
       `IllegalStateException` (fail closed, column named, never the value), and a sum that does not fit a
       `Long` is an `ArithmeticException` (exact arithmetic, no wrap).
    5. *Totals* (`Totals.of`): without a category or tag filter, each transaction counts its whole amount
       by type; with one, only its matching lines count (a Rs 2,000 transaction with Rs 1,200 of
       Groceries adds Rs 1,200 under a Groceries filter, and appears once). **Transfers are never in
       totals** (PRD L-5), even when an account filter shows one leg alone as a `Single`.
    6. *The window* (`TransactionFilter.window`) is half open, `[start of the month in the zone, start of
       the next month in the zone)` as epoch milliseconds, computed here in core; `from` is the start of
       its day and `to` includes its whole day, intersected with the month. Core takes a `ZoneId` and
       never reads the system zone: `AppServices.zone` (default `ZoneId.systemDefault()`) supplies it and
       tests pin `Asia/Kolkata`. `AppServices.zone` is captured **once per process** (a device zone change
       while the app runs is not seen); C4a decides whether the Home screen reads it per call. A month
       with an extreme year (not one a stepper produces) throws `ArithmeticException` from `window`; it is
       not clamped. A filter's own dates are bounded to years 1 to 9999.
    7. *Folding* (`LedgerEntries.fold`): with no account filter the two legs sharing a transfer group (one
       OUT, one IN) become one `Transfer(outgoing, incoming)` at the place of the first leg; with an
       account filter every leg is a `Single` (the leg on that account), including when the filter
       names both accounts. A lone leg, a leg with no group id or a damaged group (three legs, two in
       one direction, or a row that carries a group id but is not of type `TRANSFER`) stays `Single`:
       **nothing is dropped**.
    8. *Errors.* An invalid filter is `LedgerError.InvalidRange`; there is no other filter error.
    9. *Sort, person filter, `recent` and the month span* (C3c; plan amendment 2026-11-25, item 5; owner
       decisions of 2026-11-27).
       - **`TransactionSort(key, descending)`**, default `OCCURRED` descending (`TransactionSort.DEFAULT`),
         keys `OCCURRED`, `CREATED`, `UPDATED`, `AMOUNT`, `TITLE`. `month` and `search` take it (default
         argument, so existing callers are unchanged). **Every order ends with the same tie-breaks,
         ascending in both directions**: the transfer group id (the id for any other row), then the id, so
         the order is total. `AMOUNT` is the transaction's own `amount` (an itemised transaction by its
         total, a transfer by its amount, never by a line). `TITLE` ignores **ASCII** case (SQLite
         `NOCASE`; other letters compare by code point, so an accented capital sorts apart from its
         lower-case form) and puts entries **without a title last in both directions**. `search` applies
         the sort **before** the cap, so the kept entries are the first in that order.
       - **A transfer's legs stay adjacent under every key.** The two legs share `occurred_at`, `amount` and
         `title` (one draft), but `created_at` and `updated_at` come from two clock reads and can differ,
         (an edit of one side moves one leg's `updated_at` only, so they can differ by days), so for
         `CREATED` and `UPDATED` a transfer is ranked by **one value for both legs, the same in both
         directions**: `CREATED` by the pair's first write (the group's `MIN`), `UPDATED` by its last change
         (the group's `MAX`). Without that, other rows could sit between the legs at the search's fetch edge
         and cut the pair, and a `MAX` for one direction with a `MIN` for the other would make ascending
         something other than descending reversed. With an account filter (no fold), a lone leg shown as a
         `Single` ranks by its **pair's** value too, not by its own `created_at` or `updated_at`.
       - **Deviation from the plan.** The plan said `ORDER BY CASE :sortKey ...` on a bound key. The data
         layer instead maps the enum to a **constant `ORDER BY` fragment through an exhaustive `when`** over
         key and direction: no value from the caller is ever in the SQL text, only compile-time strings
         chosen by an enum, and a `CASE` could not flip the direction and would mix text and integer keys.
       - **`createdBy`** is `Set<UserId>`; empty means everyone, several are OR. It is a transaction-level
         filter over `created_by_user_id`, ANDed with the others, and it narrows `month`, `search` and the
         totals alike.
       - **Text search (C3b, `SearchText`)** is three optional text filters on `TransactionFilter`: `text`
         (title and description together, or one live line's note), `titleText` (the title only) and
         `noteText` (the description, or one live line's note). `null` is no filter. **Every word typed must
         match (AND, any order, each as a prefix, case and accent ignored), and each word may match anywhere in
         the filter's scope**: for `text`, in the title or description or in any live line's note, so "swiggy
         biryani" finds a transaction titled Swiggy whose item note says biryani; for `titleText`, in the title
         only; for `noteText`, in the description or in any live line's note. The text filters and every other
         dimension are ANDed, and `month`, `search` and the totals all follow them. A text that is not null but
         holds no word (blank, punctuation, hostile characters) **matches nothing, never everything**
         (`SearchText.toMatchTerms` returns an empty list and the query adds an always-false condition); the screen
         passes `null` for an empty box. Over `LedgerLimits.MAX_SEARCH_TEXT_LENGTH = 256` characters the filter
         refuses with `LedgerError.NameTooLong` (no text in the message). `SearchText.toMatchTerms(raw)` keeps
         letters, digits and combining marks in a word, caps the words at 8 and their length at 32 code points,
         and returns one `"word*"` term per word, each bound as its own `MATCH` parameter; it is the only way
         typed text reaches an FTS4 `MATCH`. Keeping a Devanagari word whole in the *index* is the tokenizer's
         job, not the sanitiser's: `unicode61` treats combining marks as separators, so only the **Devanagari**
         marks are declared token characters on both full-text tables (so "कुरान" does not match
         "किराना"). Other Indic scripts would need the same treatment plus a drop, recreate and `rebuild`
         migration. An emoji- or punctuation-only search has no word and finds nothing, and a note match
         counts the whole transaction amount in the totals (the match is per transaction). A transfer's two legs share title and description
         and have no notes, so both match together and the folded entry is never cut.
       - **`recent(limit)`** is the newest `limit` live entries by payment date across all months, ties in
         the fixed order, transfers folded. `limit` counts entries after folding; the query fetches
         `RecentEntries.fetchRows(limit) = 2 * limit` rows so a pair is never cut. A `limit` below 1 or
         above `MAX_SEARCH_RESULTS` is `LedgerError.InvalidRange` (fail closed, before any read).
       - **`entryMonthSpan(zone): MonthSpan?`** is the first and last month, read in `zone`, of the live
         transactions' `occurred_at` (`MonthSpan.ofInstants`); null with no live rows. The strip rule
         `min(first, now)..max(last, now)` is pure core, `MonthSpan.strip(span, now)` (just `now` when the
         span is null), so the UI never computes it.
  - *Audit keys.* `ledger_transaction`: `type`, `direction`, `amount`, `occurred_at`, `account_id`,
    `title`, `description`, `state`, `source`, `bank_ref`, `source_message_id`, `account_fragment`,
    `transfer_group_id` (no `recurring_rule_id`: E3 adds it, Q8). `transaction_line`:
    `transaction_id`, `position`, `amount`, `category_id`, `note`, `tag_ids` (the ids sorted by their
    text and joined with `,`; null when there are none).
- **Default categories** (`DefaultCategories.LIST`, `CategoryService.seedDefaults()`): the 31
  starter categories of plan §4 (27 expense, with sub-categories, including the Loan EMI system
  category, and 4 income). They are only a starting set: users create their own through `create`.
  Each has a permanent `seedKey`; its id is `CategoryId(NameBasedId.of("default_category", seedKey))`,
  so every device seeds the same ids (M2 sync will not see two "Food"). Seeding is audited with
  source `SYSTEM`, attributed to the current user and device, parents before children, `sort_order`
  following the table order within siblings. It skips any id that already exists, **tombstoned ones
  included**, so a default the user deleted is not re-created and a second call writes and audits
  nothing. It runs once, inside `FirstRunService`; installs set up before categories existed get no
  defaults (plan Q4).
- **First run** (`FirstRunService.initialise`): the user, device, current-device setting and their 3
  audit rows, then the 31 defaults and their audit rows, in one transaction; if any append fails
  (the tests fail the 10th, the 7th category), nothing at all is written. A second call gives
  `AlreadyInitialised` and seeds nothing.
- **Soft delete only (INT-3):** `delete` sets `deletedAt`; there is no hard delete. `restore` is
  audited. Lifecycle calls are idempotent: repeating one is a no-op that audits nothing.
- **The writer owns the meta:** id, timestamps, attribution and lifecycle state are set by
  `AuditedWriter`; a builder or update lambda cannot forge them.
- **Fail closed:** no identity -> `LedgerError.NotInitialised`; a current-device setting without
  its device or user -> `LedgerError.IdentityCorrupt` (never silently "new install").
- **Errors never carry user content** (names, amounts), only a kind or a limit, so they are safe
  in logs and diagnostics.
- **IDs:** `Uuid7` is strictly increasing within a process (12-bit counter, backwards-clock safe).
  `NameBasedId` is UUIDv5 over a length-prefixed encoding; its output is pinned by tests because
  devices will store these ids.

## Data it owns

Defines (and `app` persists, since A4a) these tables; they are Room schema v1 (details in `docs/architecture/data-model.md`):

| Table | Columns |
|---|---|
| `user_profile` | `id`, `display_name` |
| `device` | `id`, `user_id`, `label`; this device is named by `app_setting('current_device_id')` |
| `audit_entry` | `id`, `entity_type`, `entity_id`, `action`, `changes_json`, `user_id`, `device_id`, `source`, `at`; insert-only, immutability enforced by DB triggers |
| `app_setting` | `key`, `value`, `updated_at` |

`account` (schema v2) is defined here and persisted by `app`:
`name`, `type`, `opening_balance` (signed paise), `masked_identifier`, `issuer`, plus the currency
column the persistence layer owns.

`category` (schema v3, persisted by `app` in slice B3b; the model is defined here): `parent_id`
(null for top level), `kind` (enum name), `name`, `colour` (a `CategoryColour` key), `icon_key`
(`sym:<key>` or `emoji:<text>`, null for none), `sort_order`, `system_key` (null for a user category).

`tag` (schema v4, persisted by `app` in slice B5a; the model is defined here): `name`.

`ledger_transaction` and `transaction_line` (the models are defined here since C1a; `app` persists
them since C1c, schema v5): the audit keys above are their columns, except that a line's `tag_ids` is
not a column but the rows of the `transaction_line_tag` join table (a non-entity table; the audit check's
`keysStoredIn`, `docs/architecture/data-model.md`).

`loan` (the model is defined here since F1; `app` persists it from F2): `lender`, `name`, `account_fragment`, `emi_amount`,
`first_emi_date`, `tenure_months`, `emis_before_tracking`, `principal`, `interest_rate_bps`, `closed_on` (null while open). Its audit type is `"loan"`.

**Loan links on `LedgerTransaction` (F2, plan FD4).** `loanId` (the loan this expense is an EMI of, audited `loan_id`) and `neutralisedByLoanId` (the loan this purchase was converted into, audited `neutralised_by_loan_id`), both null by default. `init` fails closed (`IllegalArgumentException`, fixed message, no loan id) when both are set, or when either is set on anything but an expense; a stored row is rebuilt through the constructor, so the Room mapper inherits both rules. `TransactionService` never changes them (`LoanLinks` is the only writer, F3a; an edit keeps them, see the `LoanLinks` row). `LedgerError.ManagedByLoan` ("This is managed from its loan", names nothing) is the refusal for an EMI rule changed outside its loan; `:core:recurring` throws it.

**Goal link on `LedgerTransaction` (G2, plan GD4 and GD5).** `goalId` (the goal this transaction contributes to, audited `goal_id`), null by default. An expense, an income or the incoming leg of a transfer may be a contribution, an EMI included (`goalId` with `loanId` is allowed). `init` fails closed (`IllegalArgumentException`, fixed message, no id) on two cases: a transfer leg that is not `IN` (so a transfer counts once), and a converted purchase (`neutralisedByLoanId`); a stored row is rebuilt through the constructor, so the Room mapper inherits both. `TransactionService` edit, delete and restore keep the link. Its only writer is `GoalLinks` (G3, `goal` package); an expense, income or transfer of any type can contribute through it, a transfer on its incoming leg, a converted purchase never (`LoanLinks.markConverted` refuses a contribution with `GoalLinked`).

Goals (slice G) are defined here since G1 and persisted by `app` since G2 (table `goal`, schema v11). The audit type is `"goal"`; its fields are `name`, `target_amount`, `target_date` and `saved_before_tracking`. What has been saved is never stored.

Entity tables added by later slices share the `EntityMeta` columns (`id`, `created_at`,
`updated_at`, `created_by_user_id`, `created_on_device_id`, `deleted_at`, plus archive state).

## Configuration

Per CLAUDE.md §3.5, chosen by how the value varies:

- **Static limits -> typed code, `LedgerLimits`** (not user-tunable): `MAX_NAME_LENGTH = 100`
  (accounts, categories, tags, user and device names), `MAX_TITLE_LENGTH = 200`,
  `MAX_DESCRIPTION_LENGTH = 2000`, `MAX_AMOUNT = Paise.MAX_AMOUNT` (Rs 1e11),
  `MAX_LINES_PER_TRANSACTION = 50` (items are per purpose, not per product), `MAX_LINE_NOTE_LENGTH = 200`,
  `MAX_BANK_REF_LENGTH = 64`, `MAX_SEARCH_RESULTS = 500` (the search cap, entries after folding),
  `MAX_SEARCH_TEXT_LENGTH = 256` (one text filter's raw length),
  `MAX_SETTING_KEY_LENGTH = 64`, `MAX_SETTING_VALUE_LENGTH = 256`. Loans add `LoanLimits` (`loan` package):
  `MAX_TENURE_MONTHS = 600`, `MAX_RATE_BPS = 10 000` (100%), `DETAIL_ROWS = 24` (EMIs a loan's detail lists before "and n earlier"). Goals add `GoalLimits` (`goal` package):
  `DETAIL_ROWS = 24` (contributions a goal's detail lists, newest first; read by `GoalOverview.detail`). The hardcoded invariants
  (integer paise, audit on every write, soft delete, the transaction sum invariant) cannot be switched
  off.
- **Runtime-varying values -> the database (`app_setting`), via `SettingsService`**, every change
  audited: for example the budget alert threshold, upcoming-lookahead days and auto-lock timeout.
  Keys are lower-case identifiers (`[a-z][a-z0-9_]*`); `current_device_id` is reserved for
  first-run setup and cannot be written through `SettingsService`.
  **Values are written, in clear text, into the audit trail** (old and new). Use `SettingsService`
  only for non-sensitive tuning values. A future sensitive setting (a PIN, a token, anything
  secret) must not go through it; give it its own store with its own handling.
- Environment config: none in core. The time zone months are read in comes from the app's environment
  (`AppServices.zone`, default `ZoneId.systemDefault()`, read once per process) and is passed to
  `TransactionQueries` per call.

## Dependencies

- `:core:money` (`api`: `Paise` is part of the validation API).
- JDK only at runtime (`java.time`, `java.security`); Kotlin stdlib. No coroutines library: the
  `suspend` contracts need only the language feature. Slice C keeps it so (no `Flow` in core,
  slice C Q1); revisit when background inserts exist (E4 or M1b).
- Tests: JUnit 5 and Kotest (runner, assertions, property) from the `pft.kotlin-core` convention
  plugin; fixtures add `kotest-assertions-core` as an `api` dependency for the matchers.
- Depended on by: `:app` (and later `:core:budget`, `:core:recurring`).

## How to run and test

```bash
./gradlew :core:ledger:check      # tests + ktlint + detekt + the 90% JaCoCo line-coverage gate
./gradlew :core:ledger:test       # tests only
```

Tests (Kotest on JUnit 5, `core/ledger/src/test/kotlin/dev/imagh/pft/ledger/`): `Uuid7Test`,
`NameBasedIdTest` (RFC 9562 vector and pinned ids), `IdsTest`, `AuditDiffTest`, `EntityMetaTest`,
`ValidationTest`, `validation/CategoryErrorsTest`, `account/AccountServiceTest`, `account/AccountRulesTest`,
`category/CategoryIconTest` (the `icon_key` grammar, exhaustively), `category/CategoryColourTest`,
`category/CategoryTreeTest`, `category/CategoryServiceTest` (create, edit), `category/CategoryLifecycleTest`
(archive, delete, restore), `category/CategoryOrderTest` (reorder, `pickable`), `category/CategoryListsTest` (`lists`, `siblingsOf`),
`category/DefaultCategoriesTest` (the exact default table, ids, SYSTEM source, no re-seeding),
`tag/TagServiceTest` (create, rename, the name rule), `tag/TagLifecycleTest` (archive, delete, restore, the lists and `pickable`),
`goal/GoalTest`, `goal/GoalDraftTest`, `goal/GoalServiceTest`, `goal/GoalProgressTest`, `goal/GoalLinksTest`, `goal/LinkedToGoalTest`, `goal/GoalOverviewTest` (sections and order, the 24-row cap, deleted and restored contributions, one transaction per read, no writes), `validation/ValidationRequireNameFreeTest`,
`transaction/LedgerTransactionTest` and `TransactionLineTest` (audit keys, `tag_ids`), `transaction/BreakdownTest`
(every split rule, plus partition property tests), `transaction/TransactionServiceTest` (create: pinned line id,
validation, references), `transaction/TransactionEditTest` (exact audit diffs, no-op, type change, rule 3),
`transaction/TransactionItemisationTest` (several lines, reconciliation by id, foreign and tombstoned ids, positions, auto-captured facts, the fail-closed sum re-check over a faulty store),
`transaction/TransactionLifecycleTest` (delete, restore, `markVerified`, `get` order), `transaction/TransactionRestoreReferencesTest` (restore refused after a reference was deleted),
`account/AccountInUseTest`, `category/CategoryInUseTest`, `tag/TagInUseTest` (the in-use refusals), `validation/TransactionErrorsTest`,
`setup/FirstRunServiceTest` (identity plus defaults, all-or-nothing), `IdentityServiceTest`, `SettingsServiceTest`, `AuditedWriterTest` (including
rollback of the write and its audit entry), and `fakes/` tests that pin the fake runner's
rollback semantics and the matcher. Services are tested against the in-memory fakes; the same
contracts are re-tested against real Room in `app` (A4a: `RoomTransactionRunnerTest`, `IdentityRoomIntegrationTest`,
`RoomAuditedWriterIntegrationTest`).
