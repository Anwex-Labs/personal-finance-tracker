# Plan: Agent usage, round 3 (measured per PR; Sonnet orchestrator; fresh reviewer and ship agents)

- **Date:** 2026-12-09
- **Status:** approved by the owner in session (2026-12-09), including the CLAUDE.md §8 model change.
- **Scope:** process and agent tooling only; no app code. Follows `2026-12-07-agent-usage-v2.md`.

## 1. Requirement
Slice E costs less per PR, but the owner still expects to hit the weekly limit early. Cut usage further
where it now goes, without dropping a check, and make usage easy to measure.

## 2. Current state (`usage_report.py`, each message counted once)
- Per PR: slice D 37.6M on average, slice E (E1a–E4d) 22.1M (−41%). UI PRs only −17% (54.7M against 45.4M).
- The orchestrator grew on UI PRs (8.6–28.3M against 5.7–18.8M), peaking at 180–370k. It reviewed and
  viewed every golden itself, then committed, checked commits, pushed and opened the PR in that context.
- UI build phases still reached 250–330k ("screen and goldens" in one phase).
- Four Opus-orchestrated PRs (E2a, E2c, E4a, E4b) used 164M of Opus tokens.
- Earlier figures (2026-12-07) summed every transcript line; a message's usage repeats on each of its
  content-block lines, so they were 1.8–2.5× too high (ratios held).

## 3. Design & decision
| Change | Where |
|---|---|
| Orchestrator on Sonnet at every tier; T3 reviewed by a fresh Opus `code-reviewer`; T3 developer Sonnet `high` (owner decision 2026-11-18, ask first for crypto or sync) | CLAUDE.md §8 table, `/orchestrate-pr` steps 1 and 3, `/dev`, `architect.md` |
| UI step in three build phases (state, screen, goldens), then docs; the goldens phase reports what each golden shows | `/orchestrate-pr` step 2, `senior-full-stack-dev.md` |
| Shipping (commits, per-commit checks, security review, push, PR) by a fresh Sonnet `medium` agent from a commit plan and PR body written to files | `/orchestrate-pr` step 5 |
| Per-PR usage report, each message counted once, no message text printed | `tools/agent/usage_report.py`, CLAUDE.md §8 "Measure, don't guess" |

**Abstraction check (§3.3).** One standard-library script; no new framework or plugin point.

**Quality held.** Every check still runs. The T3 review moves from the orchestrator to a fresh Opus reviewer.
The orchestrator still reviews T1 and T2 and decides every fix round. The ship agent stops on a hook
failure or a High/Medium security finding instead of opening the PR.

## 6. Implementation steps (TDD-ordered)
1. **Red/Green:** `test_usage_report.py` (repeated lines counted once, orchestrator versus sub-agents,
   peaks not last, both poll kinds, runner and mutate calls, labels and privacy, project filter, `--pr`,
   `--since`, days, models, missing folder), then `usage_report.py`. The tests were written before the
   script but not run until it existed, so mutations stand in for the Red: 10 of 11 killed. The survivor
   adds one token, below the report's 0.01M display precision.
2. **Docs:** the command, the agent files, §8, `tools/agent/README.md`, root README, `code-structure.md`, learnings.

### PR breakdown
| PR | Scope | Target | Tier | Why reviewable alone |
|---|---|---|---|---|
| 1 | all of the above | `main` | T1 (tooling and process docs; a small tested script) | one purpose: agent usage round 3 |

## 11. Rollout & verification
- `python3 -I -m unittest discover -s tools/agent`: 45 tests pass on Python 3.9 and 3.15.
- `usage_report.py --since 2026-11-30` on the real transcripts reproduced the per-PR table in §2.
- **Measure after E4e and E4f:** compare E4f's row (orchestrator, peaks) with E4b–E4d, and E4e's Opus share (a T3 review only) with E4a's.
