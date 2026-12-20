# Plan: M1a slice F — the EMI anchor day (slice F plan §12 Q12)

| Field       | Value |
|-------------|-------|
| Date        | 2026-12-17 |
| Author      | architect |
| Status      | Approved 2026-12-17 (owner: yes to Q1..Q5) |
| Related ACs | PRD LN-4 (the schedule feeds the recurring engine; upcoming EMIs on their real day), R-1 (monthly schedule), R-5 (no date silently skipped); slice F plan §12 Q12; CLAUDE.md §3.8 (nothing silently altered), §3.4 (one shared month rule) |
| Plan owner  | akashg (repo owner) |

**Foundation.** Base feature branch `feat/m1a-loans` at `7efa3ae` (F6a merged, PR #150). Schema is v9
(`app/src/main/kotlin/dev/imagh/pft/app/data/PftDatabase.kt:96`). Every `file:line` below is at `7efa3ae`.
This plan is a delta to [`2026-12-14-m1a-slice-f-loans.md`](2026-12-14-m1a-slice-f-loans.md) (the "slice F
plan"); it adds steps **F5c** and **F5d** between F5b (merged) and F6b (the loan form, not started). Decisions
are **AN1..AN9** (so they are never confused with FD1..FD17, step ids or PRD codes).

---

## 1. Requirement

**Need.** A recurring rule's month-stepped dates are anchored on its **start date**
(`OccurrenceEngine.kt:91-92` → `AnchoredDates.monthsFrom(start, k·every)`). An EMI rule starts at the first EMI
not yet paid, `AnchoredDates.monthsFrom(firstEmiDate, emisBeforeTracking)` (`EmiRuleWriter.kt:86`). When the
loan's first EMI is on the 29th to 31st and that start month is shorter, the start is clamped to the month's last
day and the loan's real day is lost for ever: a first EMI on 31 Oct 2025 with 4 paid starts 28 Feb 2026 and then
falls on 28 Mar, 28 Apr ... 28 Aug 2027, while `LoanProgress.lastEmiDate` (`LoanProgress.kt:57`) says 31 Aug 2027.
Amounts, count and month are right; the **dates are wrong by up to 3 days**, which the owner sees in Upcoming and
Needs you, and which M1b's matching of an EMI debit to its schedule (LN-4, R-4) would miss. This is pinned today
by `EmiRuleWriterTest.kt:154-167` ("must flip to 31 Mar and 30 Apr when the anchor day is added").

**Done means:**
1. A recurring schedule can carry an **anchor day** (29..31) apart from its start, and the engine then puts every
   month-stepped date on `min(anchorDay, lengthOfMonth)`: 28 Feb 2026 anchored on the 31st gives 28 Feb, 31 Mar,
   30 Apr, 31 May.
2. `EmiRuleWriter.create` sets it exactly when the start was clamped, so **every EMI date equals
   `AnchoredDates.monthsFrom(firstEmiDate, emisBeforeTracking + k)`** and the rule's last date equals
   `LoanProgress.lastEmiDate`.
3. It is stored in `recurring_rule.anchor_day` (schema **v10**, `MIGRATION_9_10`), audited as `anchor_day`, fixed
   at creation, and a stored row with an inconsistent anchor fails closed naming the column, never the value.
4. Every rule without an anchor (every user-created rule, every existing row) produces exactly the dates it does
   today: the existing engine, property and catch-up tests stay unchanged and green.
5. `./gradlew check` green, ≥ 90% coverage on `:core:ledger` and `:core:recurring`; v9 → v10 passes on the JVM and
   encrypted on `pft35`.

**Out of scope.**
- An anchor day on **user-created** recurring rules (the rule form is unchanged; a user who wants "the 31st" starts
  the rule on a 31st, and the start then is the anchor).
- Back-filling existing EMI rules (AN7; none exist outside tests).
- Any UI change (AN9). F6b's preview "First EMI to track" shows the start, which stays correct.
- M1b matching (it only benefits).

## 2. Current state

**Engine (pure, `:core:recurring`, `core/recurring/src/main/kotlin/dev/imagh/pft/recurring/schedule/`)**
- `RecurrenceSchedule(frequency, every, start, endDate, maxCount)` (`RecurrenceSchedule.kt:28-34`), plain data,
  checked by `validated()` (`:42-53`), which every engine call runs first.
- `OccurrenceEngine` (`OccurrenceEngine.kt:34-70`): `dueDates`, `isDueDate`, `firstOnOrAfter`. All three reduce
  to `dateAt(k)` → `unlimitedDate(k)` (`:84-93`) and `firstIndex` → `monthIndex` (`:118-125`). `monthIndex` takes
  `floor(monthsBetween(start, lower) / step)` and steps once if that date is before `lower`; its proof only needs
  "date *k* lies in month `start + k·step`", which stays true with an anchor day. **So `unlimitedDate` is the one
  line that changes.**
- `AnchoredDates.monthsFrom(anchor, months)` (`core/ledger/.../time/AnchoredDates.kt:21-27`): the one clamp rule
  (`YearMonth(anchor) + months`, day `min(anchor.dayOfMonth, length)`), shared by budgets (`PeriodCalculator`),
  recurring and `LoanProgress` (digest `data-and-core.md`, "Month-based dates come from `AnchoredDates`").

**Rule (`core/recurring/.../RecurringRule.kt`)**
- Flat schedule fields (`:65-69`), `loanId` last with default null (`:73`), `init` runs `schedule.validated()`
  (`:85`), `schedule` getter (`:91`), `auditFields()` (`:98-122`).
- **Every engine caller reads `rule.schedule`**: `RecurringCatchUp.kt:165` (catch-up), `:269` (confirm's
  `isDueDate`), `RecurringService.kt:183` (resume's skipped dates), `RuleDates.kt:24-26`, `:44` (next date,
  upcoming). So adding the anchor to the getter reaches catch-up, confirm, skip, resume, Upcoming and Home with no
  other core change.
- `RecurringRuleEdit.applying` and `EmiRuleWriter.sync` (`EmiRuleWriter.kt:143-151`) both use `copy(...)` naming
  only what they change, so a new field is kept.
- `RecurringRuleDraft` builds user rules (`RecurringRuleDraft.kt:138`); it will never set an anchor.

**EMI writer** (`core/recurring/.../loan/EmiRuleWriter.kt`): builds the schedule at `:82-89`; KDoc `:39-42`
documents the drift as a limit.

**Room (`app/src/main/kotlin/dev/imagh/pft/app/data/`)**
- `RecurringRuleEntity` (`recurring/RecurringRuleEntity.kt:48-78`, `loan_id` last at `:78`).
- `RecurringRuleMapper.toRow` (`recurring/RecurringRuleMapper.kt:42-61`) and `toModel` (`:69-110`): explicit
  checks naming the column, then `requireScheduleInLimits` (`:154-160`), whose message names no column.
- `Migrations.MIGRATION_8_9` (`Migrations.kt:426-461`) is the `ALTER TABLE ... ADD COLUMN` pattern to copy;
  `ALL` at `:465-475`. `MigrationTest` (`app/src/testDebug/.../data/MigrationTest.kt:821-880`) has the
  `migrate8To9` tests to mirror.
- App code that builds a `RecurrenceSchedule` positionally (`RecurringEditRules.kt:165`,
  `RecurringEditValidation.kt:128`, the mapper) is untouched by an appended, defaulted parameter.
- No `ui/` caller of `AppServices.loanSchedules` exists yet (`di/AppServices.kt:272`; F6b adds the first), so **no
  EMI rule exists in any non-test database**.
- `RecurringHistoryMapper` reads only the columns it names (`ui/recurring/RecurringHistoryMapper.kt:23-36`), so
  `anchor_day` never shows in a rule's history.

**Docs that state the limit today** (each flips in F5d): `core/recurring/README.md:194-197`,
`docs/features/loans-and-emis.md:95-97`, `EmiRuleWriter.kt:39-42`, the slice F plan `:311` and `:507`,
learnings `docs/learnings/README.md:1131-1134`.

**Drift against the slice F plan:** §4 "Forward delta for G1: v10" and M1a plan `:177` ("v10 (G1)") become v11
(AN6); digest `data-and-core.md:21` lists "G1 v10".

## 3. Design & decision

**AN1 — Representation.** `anchorDay: Int?`, appended **last with default null** to `RecurrenceSchedule` and to
`RecurringRule` (after `loanId`), audited as `anchor_day`, stored in `recurring_rule.anchor_day INTEGER NULL`.
`null` means "the start's own day", which is every rule today. `RecurringRule.schedule` passes it through
(`RecurringRule.kt:91`), so every engine caller gets it (§2).
- *Why a day, not a second date:* the start already fixes the month and the phase; only the day is lost by the
  clamp. *Why on the rule, not read from the loan at run time:* the engine is pure and every caller has only the
  rule; looking the loan up in catch-up, confirm, resume, `RuleDates` and the UI previews would couple five call
  sites to loans and fail on a deleted loan. *Why not move the start earlier:* it back-dates an EMI the user
  already paid, or records it SKIPPED: wrong data (slice F plan Q12).

**AN2 — One canonical form, checked in `RecurrenceSchedule.validated()` (fails closed, `InvalidRange`, fixed
message).** `anchorDay` is either null, or **all** of: the frequency is MONTHLY or YEARLY; the start is the last
day of its month; `start.dayOfMonth < anchorDay ≤ 31`. Consequences: an anchor exists only when the start was
clamped (so the start is always due date 0, and one schedule has one representation); an anchor equal to the
start's day is refused rather than stored two ways; DAILY and WEEKLY never carry one. YEARLY is allowed because
it is the same month-stepped code path (28 Feb 2027 anchored on the 29th gives 29 Feb 2028); refusing it would be a
rule with nothing behind it.

**AN3 — The engine.** `unlimitedDate` (`OccurrenceEngine.kt:91-92`) passes the day:
`AnchoredDates.monthsFrom(start, k·every, day = anchorDay ?: start.dayOfMonth)` (and `12·k·every` for YEARLY).
`AnchoredDates.monthsFrom` gains a **defaulted third parameter** `day: Int = anchor.dayOfMonth` ("the date
`months` months after `anchor`'s month, on `day` or that month's last day"), so the one clamp rule stays in one
place (CLAUDE.md §3.4), its existing callers (`PeriodCalculator`, `LoanProgress`, `EmiRuleWriter`) and tests are
unchanged, and no new function is added. `day` outside 1..31 is `IllegalArgumentException` (a programming error;
`validated()` stops user and stored data first). `monthIndex` and `firstIndex` are unchanged (§2).

**AN4 — Fixed at creation**, like `startDate` (slice E §12 Q1). `RecurringRuleEdit` cannot change it; `sync`
leaves it (its `copy` does not name it); it is audited once, in the CREATE entry. `RecurringRule`'s KDoc list of
create-only fields (`:31`) gains it.

**AN5 — Only `EmiRuleWriter.create` sets it**: `anchorDay = firstEmiDate.dayOfMonth.takeIf { it > start.dayOfMonth }`
with `start = AnchoredDates.monthsFrom(firstEmiDate, emisBeforeTracking)` (`EmiRuleWriter.kt:86`). Then due date
*k* is `monthsFrom(firstEmiDate, emisBeforeTracking + k)` for every *k*, which is the identity the tests prove (§7)
and the reason the rule's last date equals `LoanProgress.lastEmiDate`. `RecurringRuleDraft` never sets it (no
change to `RecurringRuleDraft.kt` or the rule form). The KDoc limit at `:39-42` becomes a description of the
anchor.

**AN6 — Schema v10 by a new `MIGRATION_9_10`**, not an edit of `MIGRATION_8_9`: v9 is merged on the base and
already exists on `pft35` and in any debug install; changing a shipped migration changes Room's identity hash and
such a database would refuse to open. Migrations are forward-only (`Migrations.kt:12`). SQL copied from the
exported `10.json`: `ALTER TABLE \`recurring_rule\` ADD COLUMN \`anchor_day\` INTEGER`. No index (never queried
by), no `CHECK` (rules live in core and the mapper), no row written, so no FTS `rebuild` and nothing seeded.
**G1 moves to v11** (slice F plan §4, M1a plan `:177`, digest `data-and-core.md:21`).

**AN7 — No back-fill.** No EMI rule exists outside tests (§2: no `ui/` caller of `loanSchedules` before F6b).
Should one exist, a null anchor keeps exactly today's dates: the old behaviour, not new wrong data. A SQL back-fill
from `loan.first_emi_date` would be untested code for an unreachable case (YAGNI). §12 Q3 confirms.

**AN8 — The mapper fails closed naming `anchor_day`.** `toRow` writes it; `toModel` first validates the schedule
**without** the anchor (the existing `requireScheduleInLimits`, unchanged message), then **with** it, and an
`InvalidRange` only at that second stage is `IllegalStateException("A recurring rule row has an unexpected value
in column anchor_day")`. No stored value in any message (CLAUDE.md §3.7). If this pushes `toModel` over a detekt
limit, the two-stage check moves to a private `requireAnchorConsistent(schedule)` beside `requireStatusConsistent`.

**AN9 — No UI change.** The rule detail's "First due" shows `startDate` (28 Feb, correct;
`RecurringDetailMapper.kt:194`); Upcoming, Needs you and Home read engine dates, which become right; the rule form
builds user schedules without an anchor; `RecurringHistoryMapper` ignores `anchor_day` (§2). No new string, no
golden change.

**Abstraction check.** No new interface, class or function: two appended, defaulted fields, one defaulted
parameter on an existing shared function, one column, one migration. Rejected: an "anchor policy" object, a
loan lookup inside the engine (AN1), a per-kind engine.

**Configuration (CLAUDE.md §3.5).** None. The 29..31 bound is calendar fact, not a tunable.

## 4. Data model & schema

**v10 (F5d), `MIGRATION_9_10`.**

| Table | Change | Keys and indexes |
|---|---|---|
| `recurring_rule` | `ALTER TABLE ... ADD COLUMN anchor_day INTEGER` (nullable) | none |

- `PftDatabase.VERSION = 10`, KDoc version list, `app/schemas/.../10.json` exported (trailing newline; the first
  run after the bump fails with "Cannot find the schema file": rerun; digest `data-and-core.md:8`).
- `RecurringRuleEntity` gains `@ColumnInfo(name = "anchor_day") val anchorDay: Int?` after `loanId`.
- Canonical schema: the core model is canonical; the entity is its DTO. `anchor_day` is an audited key of
  `recurring_rule` (`RoomAuditColumnsTest` fails until model and column agree, so both land in F5d).
- Every existing row reads `anchor_day = NULL`, which is valid for every frequency (AN2).
- **Forward note (M2 sync):** a peer on a build without `anchor_day` would compute clamped dates and different
  deterministic occurrence ids for an anchored rule. M2 already requires both phones on the same schema version;
  its plan must keep that.

## 5. Flows

**Create a loan with a schedule (F6b onward).** `LoanScheduleService.create` → `EmiRuleWriter.create`: start =
`monthsFrom(31 Oct 2025, 4)` = 28 Feb 2026; anchor = 31 (> 28) → `RecurringRule(startDate = 28 Feb 2026,
anchorDay = 31, ...)` → `AuditedWriter.create` (CREATE audit with `anchor_day = "31"`) → `RecurringRuleMapper.toRow`
→ Room → SQLCipher.

**An EMI falls due.** `ForegroundCatchUp` → `RecurringCatchUp.catchUp` → `rule.schedule` (anchor 31) →
`OccurrenceEngine.dueDates` → 28 Feb, 31 Mar, 30 Apr ... → one date per transaction, linked to the loan (F5b,
unchanged). Confirm of 31 Mar passes `isDueDate`; a confirm of 28 Mar is `InvalidRange` (not a due date).

**Read back.** Room row → `RecurringRuleMapper.toModel` (anchor checked, AN8) → `RecurringRule` → the same dates on
every read and every device.

## 6. Implementation steps (TDD-ordered)

**Conventions** (slice F plan §6 "Every step" applies in full): Kotest FunSpec in
`core/recurring/src/test/kotlin/dev/imagh/pft/recurring/` and `core/ledger/src/test/kotlin/dev/imagh/pft/ledger/`;
app JVM tests under `app/src/test/kotlin/dev/imagh/pft/app/` (Robolectric, real in-memory Room via `RoomTestKit`);
migration tests in `app/src/testDebug/.../data/MigrationTest.kt`. **Start:** read `docs/learnings/DIGEST.md`,
`process.md`, `testing.md`, `data-and-core.md` (F5d also `build.md`); `graphify query` before source; check this
plan against the base branch and record drift here. **Tests** only through `python3 -I tools/agent/runner.py start
<worktree> <tag> <gradle args>`. **Proof:** see red first; **existing tests are not edited** except the one pinned
Q12 test named below (unchanged-and-green is the proof that null-anchor behaviour is preserved); mutation-check
each new guard with `runner.py mutate`.

### Step F5c — The anchor day in the schedule and the engine. Uses AN1 (schedule only), AN2, AN3
- **Red:**
  - `core/ledger/src/test/kotlin/dev/imagh/pft/ledger/time/AnchoredDatesTest.kt` (add cases): `monthsFrom(28 Feb
    2026, 1, day = 31) == 31 Mar 2026`; `(28 Feb 2026, 2, 31) == 30 Apr 2026`; `(28 Feb 2027, 12, 29) == 29 Feb
    2028`; `(30 Apr 2026, -2, 31) == 28 Feb 2026`; the two-argument call equals `day = anchor.dayOfMonth` (property
    over the existing generators); `day` 0 and 32 throw `IllegalArgumentException`.
  - `core/recurring/src/test/kotlin/dev/imagh/pft/recurring/schedule/RecurrenceScheduleTest.kt` (add cases, AN2):
    valid: MONTHLY 28 Feb 2026 with 29, 30, 31; MONTHLY 30 Apr 2026 with 31; YEARLY 28 Feb 2027 with 29.
    `InvalidRange`: DAILY or WEEKLY with any anchor; anchor equal to the start's day (28 Feb with 28; 31 Jan with
    31); a start not at its month's end (27 Feb with 31; 15 Mar with 31); anchor 32 and 0; anchor below the start's
    day (30 Apr with 29).
  - `schedule/OccurrenceEngineTest.kt` (add a "with an anchor day" context): MONTHLY 28 Feb 2026 anchor 31 →
    `dueDates(28 Feb, 31 May)` = 28 Feb, 31 Mar, 30 Apr, 31 May; `isDueDate(28 Mar)` false, `(31 Mar)` true;
    `firstOnOrAfter(1 Mar)` = 31 Mar, `(31 Mar)` = 31 Mar, `(1 Apr)` = 30 Apr; every 2 → 28 Feb, 30 Apr, 30 Jun;
    `maxCount = 2` stops after 31 Mar; `endDate = 30 Mar` excludes 31 Mar; 29 Feb 2028 (leap) anchor 30 → 30 Mar
    2028; YEARLY 28 Feb 2027 anchor 29 → 28 Feb 2027, 29 Feb 2028, 28 Feb 2029, 29 Feb 2032 after 2031; a range
    ending in year 9999 is short, not an error.
  - `schedule/OccurrenceEnginePropertiesTest.kt` (add an anchored generator and properties; **the existing ones
    are not edited**): generate `first` on day 29..31 in years 1900..2200 and `n` in 0..60; `start =
    monthsFrom(first, n)`, `anchor = first.day` when `> start.day`, else null; **oracle independent of
    `AnchoredDates`**: `first.plusMonths(n + k·every)` (JDK) for MONTHLY and `first.plusMonths(n + 12·k·every)`
    for YEARLY with `n` a multiple of 12. Properties: `dueDates` equals the oracle within the range, end and count;
    strictly increasing; splitting a range at any day loses and repeats nothing; `isDueDate` ⇔ in the list;
    `firstOnOrAfter(d)` is the first oracle date ≥ d.
  - `schedule/ScheduleTestSupport.kt`: `schedule(...)` gains `anchorDay: Int? = null`.
- **Green:** `AnchoredDates.monthsFrom(anchor, months, day = anchor.dayOfMonth)` + KDoc;
  `RecurrenceSchedule.anchorDay: Int? = null` (last) + the AN2 check in `validated()` (a private `anchorIsValid()`
  beside `endIsValid()`) + KDoc `@param`; `OccurrenceEngine.unlimitedDate` passes the day; engine KDoc (`:23-27`)
  describes the anchor.
- **Refactor:** none. `PeriodCalculatorTest`, `LoanProgressTest` and every existing engine test unchanged and
  green.
- **Docs (same PR):** `core/recurring/README.md` (the `RecurrenceSchedule` row `:48` and the MONTHLY/YEARLY lines
  `:58-61`: the anchor day, its canonical form); `core/ledger/README.md` (`AnchoredDates.monthsFrom`'s `day`);
  learnings entry + digest `data-and-core.md` line on month-based dates (`:50`): "a schedule may carry an anchor
  day, set only when its start was clamped".
- **Mutations (each killed by a named test):** drop the `?: start.dayOfMonth` fallback to the anchor only; each
  of AN2's four conditions removed or flipped; `monthsFrom` ignoring `day`; the YEARLY branch not passing the day.

### Step F5d — EMI rules carry the anchor day (Room v10). Uses AN1 (rule), AN4..AN8, §4
- **Red (core):**
  - `RecurringRuleTest` (add): `schedule` carries `anchorDay`; `auditFields()` has `anchor_day` ("31", or null)
    (the fake's `AuditFieldsCheck` fails until the property is named as the column); an inconsistent anchor (on a
    DAILY rule) fails `init` with `InvalidRange`; `applying(edit)` keeps the anchor.
  - `loan/EmiRuleWriterTest`: **flip the pinned test** `:154-167` (the only edited existing test, as its comment
    says): 31 Oct 2025, 4 paid → `startDate` 28 Feb 2026, `anchorDay` 31, `dueDates(1 Mar, 30 Apr)` = 31 Mar,
    30 Apr; rename it "a clamped start keeps the loan's day". Add: 5 paid → start 31 Mar 2026, anchor null; first
    EMI 30 Jan 2026, 1 paid → 28 Feb, anchor 30, next 30 Mar; first EMI 29 Jan 2027 (non-leap Feb), 1 paid → 28 Feb
    2027 anchor 29; first EMI on the 28th → never anchored; `sync` after an amount and tenure change keeps the
    anchor (read back). **Property:** for `firstEmiDate` on days 28..31 across years 2000..2100, `emisBeforeTracking`
    0..36 and tenure `> before`, with the start inside the 366-day limit (fix `today` per case): the rule's due date
    *k* equals `AnchoredDates.monthsFrom(firstEmiDate, before + k)` for every *k* < count, and its last due date
    equals `LoanProgress.of(loan, emptyList()).lastEmiDate`.
  - `loan/RecurringCatchUpEmiTest` (add): an AUTO EMI rule for 31 Oct 2025 / 4 paid caught up on 1 May 2026 writes
    EMIs dated 28 Feb, 31 Mar, 30 Apr (each linked, UNVERIFIED, one CREATED occurrence each); a second run writes
    nothing; a CONFIRM rule's `confirm(28 Mar)` is `InvalidRange` with nothing written and `confirm(31 Mar)` writes
    the linked EMI.
  - `loan/LoanScheduleLifecycleTest` (add): close on 5 Mar 2026 and reopen on 1 May 2026 record 31 Mar and 30 Apr
    as SKIPPED (not 28 Mar, 28 Apr).
- **Red (app):**
  - `MigrationTest` (`app/src/testDebug/.../data/MigrationTest.kt`): `migrate9To10`: a v9 database holding a loan,
    an EMI rule and a plain rule migrates with `anchor_day` NULL on both and every other column unchanged; Room's
    validation passes; audit triggers survive; the eight FTS sync triggers are untouched (no content table
    written); a v9 file database opens through `PftDatabase` at v10 and catch-up dates of the old rule are
    unchanged.
  - `data/recurring/RecurringRuleMapperTest`: `anchor_day` round-trips (31 and null); fail closed, each naming
    `anchor_day` and no value: set on a DAILY row, 32, equal to the start's day, start not at month end; an
    out-of-limits schedule without an anchor keeps today's message.
  - `data/recurring/RoomRecurringRuleRepositoryTest`: an anchored EMI rule round-trips through Room.
  - `data/recurring/RoomRecurringEmiIntegrationTest` (add): over Room, `loanSchedules.create` for 31 Oct 2025 /
    4 paid, then catch-up → EMIs on 28 Feb, 31 Mar, 30 Apr, and `LoanOverview.detail` counts them.
  - `RoomAuditColumnsTest`: passes with `anchor_day` (no edit expected; it fails until F5d's model and column agree).
- **Green:** `RecurringRule.anchorDay: Int? = null` (last) in the constructor, `schedule` getter, `auditFields()`,
  KDoc (create-only list `:31`, `@param`); `EmiRuleWriter.create` sets it (AN5), KDoc `:39-42` rewritten;
  `RecurringRuleEntity.anchorDay`; `RecurringRuleMapper` `toRow`/`toModel` + AN8 check; `PftDatabase.VERSION = 10`
  + KDoc list; `Migrations.MIGRATION_9_10` (KDoc in the `MIGRATION_8_9` style: why `ADD COLUMN`, nothing
  written, no back-fill and why) + `ALL`; `app/schemas/.../10.json`.
- **Instrumented:** `EncryptedMigrationTest` + `EncryptedDatabaseTest` together on `pft35`; they must fail with
  "A migration from 1 to 10 was required but not found" with `MIGRATION_9_10` removed from `ALL` (digest
  `data-and-core.md:14`).
- **Refactor:** none.
- **Phases** (`/orchestrate-pr` step 2): (1) core (`RecurringRule`, `EmiRuleWriter`, core tests); (2) Room
  (entity, mapper, migration, `10.json`, app tests, instrumented run); then docs on Sonnet `medium`.
- **Mutations:** `EmiRuleWriter` setting the anchor always (anchor == start day is refused → test fails) and never;
  `takeIf { it >= ... }`; the mapper dropping the anchor on read or on write; the AN8 check removed; `MIGRATION_9_10`
  removed from `ALL`.

**As built (F5d, 2026-12-18).** `RecurringRule.anchorDay` (last parameter, audit key `anchor_day`, create-only);
`EmiRuleWriter.create` sets it only when `firstEmiDate.dayOfMonth > start.dayOfMonth` (an anchor equal to the start's
day is refused by the schedule, so the writer anchors only a clamped start), and `sync` keeps it; Room v10 with
`MIGRATION_9_10` (`ALTER TABLE recurring_rule ADD COLUMN anchor_day INTEGER`, nothing written, no back-fill) and
`10.json`. Decisions the plan did not spell out:
- `RecurringRuleMapper` checks the anchor in two stages in a private `requireAnchorConsistent` (the AN8 fallback, taken
  up front): the schedule without the anchor must be in limits, then with it the anchor must be canonical, and the
  failure names `anchor_day`. It **delegates the canonical-form rules to core's `RecurrenceSchedule.validated()`**
  instead of copying them, so the mapper and core cannot disagree.
- Two existing `MigrationTest` tests needed edits for the version bump: the "migrations so far" list test gains
  `9 to 10`, and the v8 file-database test now asserts `PftDatabase.VERSION` instead of a literal 9.
- The identity "due date *k* equals `first.plusMonths(before + k)`" is proven by a 1500-iteration property against a
  JDK `LocalDate` oracle, plus the last date equalling `LoanProgress.lastEmiDate`.
- `runner.py mutate` prints "NO TESTS RAN" for `connectedDebugAndroidTest` runs (it cannot parse their results), so the
  instrumented mutation (`MIGRATION_9_10` removed from `ALL`) was read from the Gradle log.
- `10.json` was exported on the second run (the first compile only builds the schema; run the tests again).

### PR breakdown (incremental — required)

**Target branch.** The slice F base `feat/m1a-loans`. Short branches `docs/m1a-loans-anchor-day-plan`,
`feat/m1a-loans-f5c`, `feat/m1a-loans-f5d`. F-final (slice F plan) carries all of it to `main`.

| PR | Scope (which steps) | Target | Depends on | Tier (CLAUDE.md §8) | Why it's independently reviewable |
|----|---------------------|--------|------------|---------------------|-----------------------------------|
| F5-anchor plan | this plan; slice F plan pointers (§12 Q12 answered, steps F5c/F5d and PR rows, F5a "As built" `:311` points here, §4 G1 → v11); M1a plan `:177` G1 → v11; digest `data-and-core.md:21` | `feat/m1a-loans` | F6a (merged) | T0 docs only | one document and its pointers |
| F5c | anchor day in `RecurrenceSchedule`, `OccurrenceEngine`, `AnchoredDates` | `feat/m1a-loans` | plan PR | **T2**: pure date maths under an existing property suite plus an independent oracle (as E1a/E1b); bump to T3 if the diff leaves `schedule/` and `time/` | one pure concern; behaviour-preserving for every existing rule (old tests untouched) |
| F5d | `RecurringRule.anchorDay`, `EmiRuleWriter` sets it, Room v10, mapper, migration | `feat/m1a-loans` | F5c | **T3**: schema + migration, `data/` path bump, drives unattended money writes (catch-up dates) | one column and the one writer that uses it |

F6b (loan form) waits for F5d. F5c could merge alone with no behaviour change (no rule has an anchor until F5d),
so it is independently revertable; F5d reverts to the drifting dates with a harmless unused v10 column (Room never
downgrades, so after a v10 install revert by a forward fix).

## 7. Test plan

**Unit (core, Kotest, ≥ 90% on `:core:ledger`, `:core:recurring`):** `AnchoredDatesTest` (the `day` parameter,
named cases, default-equals-old property); `RecurrenceScheduleTest` (every AN2 accept and refuse);
`OccurrenceEngineTest` (named month-end, leap, interval, count, end, year-9999 cases with an anchor);
`OccurrenceEnginePropertiesTest` (anchored generator against an independent JDK oracle; ordering, splitting,
`isDueDate`, `firstOnOrAfter`); `RecurringRuleTest` (getter, audit key, fail closed, edit keeps it);
`EmiRuleWriterTest` (flipped pin, named loans, sync keeps it, the identity property against `LoanProgress`);
`RecurringCatchUpEmiTest` (real ledger over `LedgerTestKit`: real-day EMIs, idempotent, confirm on the clamped day
refused); `LoanScheduleLifecycleTest` (skipped dates on the real days).

**Integration (app, Robolectric, real in-memory Room):** `migrate9To10`; `RecurringRuleMapperTest`;
`RoomRecurringRuleRepositoryTest`; `RoomRecurringEmiIntegrationTest`; `RoomAuditColumnsTest`. **Instrumented on
`pft35`:** encrypted migration 1 → 10.

**Edge and failure cases:** first EMI on the 28th (never anchored), 29th (only February clamps), 30th, 31st;
leap and common Februaries; a start already on the anchor day (no anchor); every 2 months; count and end date
cutting an anchored date; corrupt rows (anchor on DAILY, 32, equal, start not at month end); an unchanged v9 rule
after migration.

**Acceptance criteria → tests**

| AC | Test |
|---|---|
| LN-4 upcoming EMIs on the loan's real day | `EmiRuleWriterTest` (identity property), `RecurringCatchUpEmiTest`, `RoomRecurringEmiIntegrationTest` |
| R-1 monthly schedule semantics preserved for every other rule | existing `OccurrenceEngineTest`, `OccurrenceEnginePropertiesTest`, `PeriodCalculatorTest` unchanged and green |
| R-5 skipped dates visible and correct | `LoanScheduleLifecycleTest` |
| INT-2 audited | `RecurringRuleTest` (`anchor_day` key), `RoomAuditColumnsTest` |
| Schema change by migration, fail closed on read | `migrate9To10`, `RecurringRuleMapperTest`, encrypted migration on `pft35` |
| CLAUDE.md §3.7 no values in errors/logs | mapper messages asserted to name the column only |

## 8. Security considerations

- **Untrusted input:** a stored row (corrupt, or synced in M2) is untrusted: the mapper validates `anchor_day`
  (AN8) and `RecurringRule.init` re-checks (AN2); both fail closed with fixed messages and no value. No user input
  reaches the field (only `EmiRuleWriter` computes it from a validated loan).
- **Queries:** one fixed `ALTER TABLE` statement; no new query.
- **Invariants (§3.8):** no generated transaction is dropped, merged or altered; dates only move to the loan's
  real day for rules created after F5d; existing rows keep their dates; nothing is back-dated or auto-skipped.
- **Privacy:** no new log event; the day is not logged.
- **Android surface / dependencies:** none.

## 9. Documentation updates (all required surfaces)

| Surface | What | PR |
|---|---|---|
| Inline KDoc | `AnchoredDates.monthsFrom` (`day`); `RecurrenceSchedule` (`anchorDay`, AN2); `OccurrenceEngine` (MONTHLY/YEARLY lines); `RecurringRule` (`anchorDay`, create-only list); `EmiRuleWriter` (`:39-42` rewritten); `RecurringRuleEntity`, `RecurringRuleMapper` (the check list `:32-38`), `MIGRATION_9_10`, `PftDatabase` version list | F5c, F5d |
| `core/ledger/README.md` | `AnchoredDates.monthsFrom(anchor, months, day)` | F5c |
| `core/recurring/README.md` | `RecurrenceSchedule` row and the MONTHLY/YEARLY rules (F5c); "The rule built for an EMI" gains the anchor and the **Known limit** paragraph `:194-197` is replaced by the behaviour (F5d) | F5c, F5d |
| `app/README.md` | `PftDatabase` `VERSION = 10`, `MIGRATION_9_10` (`:210`); the `data/loan` row's `recurring_rule` columns (`:219`) gain `anchor_day` | F5d |
| `docs/features/loans-and-emis.md` | replace the "Known limit" bullet (`:95-97`) with: "A loan whose first EMI is on the 29th to 31st keeps that day; in a shorter month the EMI falls on the month's last day, then returns to the real day" | F5d |
| `docs/features/recurring.md` | none (user rules unchanged); checked, no edit | — |
| `docs/architecture/data-model.md` | "Version 10 (F5d)" section after `:563`; version table (`:583`); `recurring_rule` column list; regenerate the ER diagram (`python3 tools/erdiagram/erdiagram.py`, now from `10.json`; the `erdiagram-fresh` push hook fails otherwise); the renumber note (`:598`, G1 v11) | F5d |
| `docs/architecture/code-structure.md` | none (no new module or package) | — |
| `docs/plans/2026-12-14-m1a-slice-f-loans.md` | §12 Q12 answered; F5c/F5d steps (pointer to this plan) and PR rows; F5a "As built" `:311`; §4 forward delta G1 → v11 (plan PR); "As built (F5c/F5d)" notes (each PR) | all |
| `docs/plans/2026-10-28-m1a-core-ledger.md` | v10 row (`:177`) becomes F5d `recurring_rule.anchor_day`, G1 v11 | plan PR |
| `docs/learnings/README.md` + digest | one entry per PR; `data-and-core.md:21` (G1 v11, F5d v10) in the plan PR; `:50` gains the anchor-day rule (F5c); learnings `:1134` "month-end EMI day open (plan Q12)" closed by pointer (F5d) | all |
| Root `README.md` | schema version, if it states one (F-final already updates status) | F5d |

## 10. Risks & mitigations

| Risk | Impact | Mitigation |
|------|--------|------------|
| The engine change shifts a date for a rule without an anchor | wrong dates for every recurring rule and budget | default param keeps the old call identical; existing engine, property and `PeriodCalculator` tests untouched and green; a property that the two-argument `monthsFrom` equals `day = anchor.dayOfMonth` |
| The oracle shares the code it tests | a wrong rule passes | the anchored property's oracle is the JDK's `plusMonths` from the real first date, not `AnchoredDates` |
| Two representations of one schedule (anchor == start day) | different audit and M2 rows for the same dates | AN2 refuses it; `EmiRuleWriter` sets the anchor only when greater |
| An anchor edited later moves past occurrences off their dates | orphaned or duplicate occurrences (ids are per due date) | AN4: fixed at creation; no edit path; `sync` keeps it (tested) |
| Amending `MIGRATION_8_9` instead | `pft35` and debug v9 databases refuse to open | AN6: new v10 migration; encrypted run on `pft35` |
| G1 plans for v10 | two v10 migrations | plan PR renumbers G1 to v11 in the slice F plan, M1a plan and digest |
| `RecurringRuleMapper.toModel` exceeds a detekt limit | F5d stalls | AN8 names the fallback (`requireAnchorConsistent`) up front |
| M2 peers on different builds | different occurrence ids for anchored rules | §4 forward note for the M2 plan (same schema version on both phones) |

## 11. Rollout & verification

1. Each PR: `check --no-build-cache` green through `runner.py start`; coverage ≥ 90% on `:core:ledger`,
   `:core:recurring`, `:core:budget`; mutation list of the step all killed.
2. F5d: `migrate9To10` on the JVM; `EncryptedMigrationTest` + `EncryptedDatabaseTest` on `pft35` against the
   current v9 emulator database (it opens at v10, the pre-migration backup is written, search still works).
3. **End to end** (after F6b lands, since F6b is the first screen that creates an EMI rule; record it in F6b's
   walk-through): on `pft35`, emulator date 1 May 2026 (`adb root`, then `date`), create "HDFC Bank, ₹10,000, first
   EMI 31 Oct 2025, 24 months, 4 already paid, ask me first": Needs you lists 28 Feb, 31 Mar and 30 Apr (not
   28 Mar, 28 Apr); confirm 31 Mar; Home's Upcoming next shows 31 May; the loan detail's last EMI reads Sep 2027
   and the rule detail's count matches. Until F6b, the same flow is proven at Room by
   `RoomRecurringEmiIntegrationTest`.
   **Status (F6b, 2026-12-18): done on `pft35` (date 1 May 2026).** The preview read "First EMI to track: Feb 28,
   2026" and "3 past EMIs will wait for you"; Needs you listed 28 Feb, 31 Mar and 30 Apr (not 28 Mar or 28 Apr) and
   the rule read "next May 31"; confirming 31 Mar moved the loan to "5 of 24 paid". Not checked: Home's Upcoming
   list, the loan detail's last EMI (F6c) and the loan edit form (reachable from F6c).
4. **Rollback:** F5c reverts cleanly (no rule has an anchor before F5d). F5d before any v10 install reverts
   cleanly; after one, prefer a forward fix (Room never downgrades); a reverted build would ignore the column and
   return to clamped dates for anchored rules.

## 12. Open questions

**Answered 2026-12-17: the owner accepted every default (Q1..Q5 all Yes).** The "Default" column below is the decision; slice F plan §12 Q12 is recorded as answered.

| # | Question | Default |
|---|---|---|
| Q1 | Slice F Q12: add the anchor day to `recurring_rule` (this plan) rather than accept the 28th-drift? The request for "the anchor day PR" reads as Yes; confirm so §12 Q12 can be recorded as answered. | **Yes** |
| Q2 | Ship it as a **new v10 migration** (G1 moves to v11) rather than editing the merged `MIGRATION_8_9`? | **Yes**, v10 (AN6) |
| Q3 | No back-fill of existing EMI rules (none exist outside tests before F6b; a null anchor keeps today's dates)? | **Yes**, no back-fill (AN7) |
| Q4 | Two code PRs (F5c engine, T2; F5d rule + Room v10, T3) rather than one T3 PR? | **Yes**, two |
| Q5 | Anchor day only on EMI rules: the recurring rule form does not offer it to user-created rules? | **Yes** (out of scope; roadmap only if asked) |
