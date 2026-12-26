# Plan: Roadmap improvement phases (observability, security, optimisation, analytics)

| Field       | Value |
|-------------|-------|
| Date        | 2026-12-25 |
| Author      | architect |
| Status      | Approved (owner, 2026-12-25; §12 defaults apply) |
| Related ACs | PRD §3.7 / §9 "Observability without leakage", §8 SEC-1..SEC-6, §8.1 REL-1 (roadmap R-6), §9 "Responsiveness", §10 success metrics; CLAUDE.md §3.7, §3.8, §3.9 (no premature optimisation) |
| Plan owner  | akashg (repo owner) |

**Foundation.** `main` at `f02b2efa` (slice G plan merged, PR #161). Docs only: no code, schema or build change. Every line reference below was taken at that commit.

**Why this plan is short.** The owner asked to *add* phases for observability, security, optimisation and analytics and said "we will plan later". So this plan only **records the four phases on the roadmap** with a scope sketch, the binding constraints and the existing work each one must not duplicate. Each phase gets its own architect plan (and research note where §3 says so) when the owner picks it up. Phase ids are **P-1..P-4** (decisions here are **PD1..PD6**).

---

## 1. Requirement

**Need.** Four cross-cutting concerns have no home on the roadmap beyond scattered items in the M1a plan's slice H and a few PRD rows. Without a tracked phase each, improvements in these areas either get bolted onto feature slices (making those PRs larger) or get lost in plan open questions (the problem PRD §6.2 was created to solve, `docs/PRD.md:89`).

**Done means:**
1. PRD §6 has a new **§6.3 Improvement phases** table with four rows, P-1 Observability, P-2 Security hardening, P-3 Optimisation, P-4 Analytics, each giving: scope sketch, what it builds on (so slice H and roadmap R-3/R-5/R-6 are not duplicated), the binding constraints, a candidate placement, and status "Future; needs its own plan".
2. The §6 milestone overview (`docs/PRD.md:69-75`) points to §6.3 in one line.
3. A decisions-log row (decision 39) records the owner's ask and that planning is deferred.
4. The learnings log has an entry, and the digest's `process.md` gains the standing rule "improvement phases are P-n in PRD §6.3".

**Out of scope.** Any detailed plan, research, code, test, dependency or schema change for any phase. Scheduling the phases against M1a/M1b/M1c (only a *candidate* placement is written; the owner places them when planning). Reopening slice H (H1/H2/H3), roadmap R-3, R-5 or R-6, which keep their own scope.

## 2. Current state

What each phase would build on, so the phase rows point at it rather than restate it.

- **Observability.**
  - Safe logging exists: `app/src/main/kotlin/dev/imagh/pft/app/log/SafeLog.kt:17`, guarded by `app/src/test/kotlin/dev/imagh/pft/app/log/LoggingScanTest.kt:19`.
  - The diagnostics screen is planned but not built: M1a plan slice H2 (`docs/plans/2026-10-28-m1a-core-ledger.md:455-459`), with the launch-failure screen (roadmap R-3, `docs/PRD.md:95`).
  - The PRD asks for parser hit/miss counts, last sync and last email fetch (`docs/PRD.md:285`), and an "ingestion last ran" health indicator (`docs/PRD.md:303`). These arrive with M1b/M1c, not M1a.
- **Security.**
  - SEC-1..SEC-6 (`docs/PRD.md:256-263`). SQLCipher and the Keystore key are in place (A4b, decision 34).
  - App lock and release signing are slice H1/H3 (`docs/plans/2026-10-28-m1a-core-ledger.md:451-466`), with the SQLCipher 4.10.0 bump for CVE-2025-6965 as an H3 follow-up (`:466`).
  - The OWASP dependency check is wired (`build.gradle.kts:97`) and runs in the PR security step (`docs/TECHNICAL.md` §5).
  - The release gate (REL-1, `docs/PRD.md:277`) and its method (roadmap R-6, `docs/PRD.md:98`) cover *release-time* review. P-2 is the *continuous* work that a review finds or that falls outside a single release.
- **Optimisation.**
  - The target is under ~200 ms at 50k transactions (`docs/PRD.md:282`, still **[Proposed]**).
  - The only planned measurement is H3's refactor step (`docs/plans/2026-10-28-m1a-core-ledger.md:464`) and the APK-size follow-up (`:467`, about 21 MB from four SQLCipher ABIs).
  - R8 is on and guarded by `:app:verifyReleaseShrink` (`:465`).
- **Analytics.**
  - Financial insights (statistics and graphs) are already roadmap R-5 / M3 (`docs/PRD.md:97`, `:375-379`). R-8 is the Insights tab slot (`:100`).
  - The PRD's success metrics (`docs/PRD.md:287-295`: ≥ 80% captured automatically, ≥ 99% parsed correctly, 0 unresolved duplicates, reconcile time, device agreement) have **no measurement planned anywhere**.
  - SEC-5 forbids analytics or crash SDKs that transmit financial content (`docs/PRD.md:262`).

**Where it lands:** `docs/PRD.md` §6 (new §6.3 after `:110`), §12 (new row after `:350`), `docs/learnings/README.md`, `docs/learnings/digest/process.md`.

## 3. Design & decision

**Recommended:** a new PRD **§6.3 Improvement phases** table, separate from §6.2. §6.2 is a list of single deferred items, and these are multi-PR phases that will collect items. Each row is a tracking stub, like slice I's stub in the M1a plan (`docs/plans/2026-10-28-m1a-core-ledger.md:440-447`).

- **PD1. Ids are P-1..P-4.** No `P-` prefix is in use in the PRD (the prefixes in use are AD, B, D, E, G, INT, L, LN, R, REL, S, SEC, X, Y). This avoids another "R-n means two things" clash (digest `process.md`: "always write roadmap R-n").
- **PD2. One table row per phase**, with columns: Phase · Scope sketch · Builds on (not duplicated) · Binding constraints · Candidate placement · Status. When a phase is planned, its row gains a link to the plan, and a §6.2 item that moves into a phase is marked "moved to P-n" (not deleted).
- **PD3. P-1 Observability.**
  - *Scope:* go further than H2. Local-only structured counters for catch-up runs, migrations and, from M1b/M1c, parser hits and misses and ingestion or sync last-ran. A local crash record holding a fixed code and no exception text. The health indicator (`docs/PRD.md:303`). Export of diagnostics, masked (decision 17).
  - *Constraints:* CLAUDE.md §3.7 and SEC-5: nothing transmitted, and no amounts, payees, message text, account ids or tokens. A new log store is a schema change (T3 when planned).
  - *Candidate placement:* after H2, growing with M1b/M1c.
- **PD4. P-2 Security hardening.**
  - *Scope:* a written threat model in `docs/architecture/`, kept current. Test-enforced manifest checks (no exported components, `allowBackup` off, only the allowed scopes) and `FLAG_SECURE` coverage. A dependency-update cadence beyond the per-PR scan. Fixes that the R-6 review raises but a release does not block on. Hardening reviews before M1b (untrusted SMS) and M1c (OAuth, Drive).
  - *Constraints:* Rule C. Crypto and key handling are T3 and need the owner asked first (CLAUDE.md §8).
  - *Candidate placement:* after R-6's method exists, before M1b's SMS receiver.
- **PD5. P-3 Optimisation.**
  - *Scope:* **measure first** (CLAUDE.md §3.9). Seed 50k transactions, time the §9 screens, and confirm or set the 200 ms target (it is [Proposed]). Then fix only what fails: query plans and indexes (indexes are a migration, so T3), startup time, the APK size (`abiFilters`), and background battery use.
  - *Constraints:* any new benchmark or profile dependency (for example Macrobenchmark or baseline profiles) needs the plan to justify it against the stack (CLAUDE.md §2).
  - *Candidate placement:* H3's measurement is the baseline; P-3 follows if it misses.
- **PD6. P-4 Analytics, defaulting to measuring the app, not the money.**
  - *Scope:* on-device, derived (never stored) figures for the §10 success metrics: the auto-captured versus manual share (from each transaction's source), parse correctness (from review corrections and the parse log), unresolved duplicates, and time to reconcile. Shown on diagnostics or a small screen.
  - *Out of P-4:* financial insights stay roadmap R-5 / M3.
  - *Constraints:* SEC-5 (no SDK, nothing leaves the device) and INT-6 (derived, not stored).
  - *Candidate placement:* after M1b, when there is auto-captured data to measure. Q1 asks the owner to confirm this reading of "analytics".

**No new abstraction.** Docs only.

## 4. Data model & schema

No schema change. (P-1 and P-3 may need migrations when planned. Their rows say so, so the tier is set right then.)

## 5. Flows

None. This is a docs-only change. The process flow it sets up:

1. The owner picks a phase.
2. `/architect` writes `docs/plans/<date>-p<n>-<slug>.md`, plus research in `docs/research/` for P-2's threat model and P-3's measurement method.
3. The §6.3 row gains the plan link.

## 6. Implementation steps (TDD-ordered)

TDD does not apply: there is no production code and no testable behaviour. Each step's check is a review of the doc text against §3, plus the commit-time hooks (trailing whitespace, end-of-file, gitleaks).

### Step 1: PRD §6.3 table and §6 pointer
- **Change:** in `docs/PRD.md`, add `### 6.3 Improvement phases` after the §6.2 table (after `:110`). It gets one sentence of purpose, then the four rows exactly as PD3..PD6 describe, with columns per PD2. Add one line under the §6 milestone table (`:75`): "Cross-cutting improvement phases (observability, security, optimisation, analytics) are tracked in §6.3."
- **Check:** each row names what it builds on (§2) and its constraints. No row restates H1/H2/H3, R-3, R-5 or R-6 scope. Every id is written as "P-n". Cite: §3 PD1..PD6.

### Step 2: Decision 39
- **Change:** add row 39 to PRD §12 after decision 38 (`docs/PRD.md:350`): "**Improvement phases.** Observability, security hardening, optimisation and analytics are tracked as phases P-1..P-4 (§6.3). Each is planned later with its own architect plan; P-4 means measuring the app against §10, while financial insights stay roadmap R-5. Plan: `docs/plans/2026-12-25-roadmap-improvement-phases.md`", dated 2026-12-25. Adjust the P-4 wording if Q1 is answered otherwise.
- **Check:** the numbering continues from 38. Cite: §3 PD6, §12 Q1.

### Step 3: Learnings
- **Change:** append `### 2026-12-25 — P0: improvement phases on the roadmap (docs only)` to `docs/learnings/README.md`. In `docs/learnings/digest/process.md`, add the bullet "Cross-cutting improvement phases are P-n rows in PRD §6.3; a phase is planned by its own architect plan, and §6.2 items that move into it are marked, not deleted [2026-12-25]".
- **Check:** `process.md` stays well under 48 KB (it is about 3 KB). Cite: §3 PD1, PD2.

### PR breakdown (incremental — required)

**Target branch.** This is a small change: one branch, `docs/roadmap-improvement-phases`, from `main`, with one PR to `main`. Three commits, one per step (each is a single concern and leaves the tree green).

| PR | Scope (which steps) | Target | Depends on | Tier (CLAUDE.md §8) | Why it's independently reviewable |
|----|---------------------|--------|------------|---------------------|-----------------------------------|
| 1  | Steps 1–3, plus this plan file | `main` | none | **T0**: docs only, no code, build or schema change; the orchestrator does it | One coherent roadmap addition that a reviewer reads in a few minutes |

## 7. Test plan

There are no automated tests, because nothing executable changes. The suite still runs on push through the pre-push hook (`tools/agent/runner.py prepush`) and must stay green. The only acceptance criterion is "the phases are recorded", checked by the reviewer against §1 "Done means".

## 8. Security considerations

- The docs contain no secrets, paths to protected material, or financial or personal data.
- The phase rows must not weaken an invariant. In particular, P-1 and P-4 restate SEC-5 and CLAUDE.md §3.7 as binding, so a later plan cannot read "analytics" or "observability" as licence to send anything off the device.
- The security review (`docs/TECHNICAL.md` §5) for this PR is "docs only, no attack surface change", recorded in the PR.

## 9. Documentation updates (all required surfaces)

| Surface | Change |
|---|---|
| `docs/PRD.md` | §6 pointer line, new §6.3 table, §12 decision 39 |
| `docs/learnings/README.md` | new dated entry |
| `docs/learnings/digest/process.md` | one standing-rule bullet |
| `docs/plans/2026-12-25-roadmap-improvement-phases.md` | this plan (Status → Approved once the owner answers §12) |
| Inline, module READMEs, `docs/features/`, `docs/architecture/`, `code-structure.md`, root README | none: no code, module or behaviour change |

There is no graphify refresh: no code structure changed. Docs nodes refresh on the next `graphify update .`, and running it is harmless.

## 10. Risks & mitigations

| Risk | Impact | Mitigation |
|------|--------|------------|
| Phase scope overlaps slice H or R-3/R-5/R-6, and work gets done twice or falls between them | Wasted PRs, or a gap | PD2's "Builds on" column names the owning item, and §6 Step 1's check forbids restating it |
| "Analytics" read as usage telemetry that leaves the device | Breaks SEC-5 and §3.8 | PD6 binds P-4 to on-device derived figures; Q1 confirms with the owner |
| Optimisation started before measuring | Premature complexity (CLAUDE.md §3.9) | PD5 makes measurement P-3's first step |
| The phases become a dumping ground | A row too big to plan | Each phase ships as its own sequence of small PRs, sized in its own plan |

## 11. Rollout & verification

- Read the rendered `docs/PRD.md` §6.3 on the PR. All four rows are present, each with the six PD2 columns, and the links and line references resolve.
- `grep -n "P-[1-4]" docs/PRD.md` shows the §6 pointer, the four rows and decision 39, and no other meaning of `P-n`.
- The pre-commit and pre-push hooks pass.
- Rollback: revert the PR. Nothing depends on it.

## 12. Open questions

The owner said planning comes later, so each question has a default that applies if it is not answered. None of them blocks this docs PR.

| # | Question | Proposed default |
|---|---|---|
| Q1 | What does **"analytics"** mean here: (a) measuring the app against the §10 success metrics (capture rate, parse accuracy, duplicates, reconcile time), (b) financial insights such as spending trends, or (c) app-usage telemetry (screens and features used)? | (a). (b) is already roadmap R-5 / M3, so P-4 links to it rather than duplicating it. (c) is only acceptable on-device, and it is not included unless the owner asks. |
| Q2 | Where do the phases sit in the sequence: as named phases between milestones (for example after M1a acceptance), or as unscheduled tracks the owner pulls from at any time? | Unscheduled tracks with the candidate placements in §3 PD3..PD6. PRD §16 item 1 still holds: no M1b work until M1a is accepted. |
| Q3 | Should anything currently in slice H (H2 diagnostics, the H3 50k measurement, the SQLCipher bump) move into P-1, P-2 or P-3? | No. Slice H keeps them, as M1a acceptance needs them, and the phases build on H. |
