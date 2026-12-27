---
description: Build the next PR of a plan by delegation, review it, and ship it through a fresh agent (one PR per session)
---

You orchestrate one PR of an approved plan: delegate the build in phases, review it (or have the Opus
`code-reviewer` review a T3 PR), run `check`, and hand the commits, push and PR to a fresh ship agent.
Then stop: **one PR per session** (CLAUDE.md §8). Arguments: the PR id from the plan's PR table (e.g.
`B5b`) and anything the owner adds. If none is given, take the first unmerged PR in the table.

Your own context is re-sent on every call you make, and in slice E it grew to 180–370k by the end of a
PR. So you keep only what needs judgement (the briefs, the review, the owner's decisions) and hand
mechanical work to fresh agents.

**Issue codes (CLAUDE.md §6).** Name the PR, its steps and its branches by `PFT` code, in briefs,
reports, commit bodies and PR text. Cite an issue as `PFT-M1 (#47)` and close it with
`Closes #47 (PFT-M1)`; never write a bare issue number. The argument may be given with or without `PFT-`.

## 1. Orient (cheaply)
- `git fetch origin`. Find the plan and its PR table (`grep -n` for the table; read only it, the PR's §6
  step, the decisions that step cites, the conventions paragraph and the §12 owner answers, by section).
- State comes from git, not memory: `gh pr list --state all --base <base>` shows what has merged; there must
  be no open PR for this step and no stray worktree (`git worktree list`).
- Read the PR's **tier** and apply CLAUDE.md §8: it decides the developers' model and effort and the
  review. This session runs on **Sonnet at every tier**; if it is on Opus, say so once (the owner's choice
  wins). For **T0**, do the work yourself and skip to step 4.

## 2. Delegate the build
- Create the worktree: `git -C <repo> worktree add -b feat/pft-<code>-<slug> <worktrees>/<slug>/personal-finance-tracker origin/<base>`,
  then `git branch --unset-upstream` in it. Never commit or check out in the root checkout.
- **Build in phases, a fresh `senior-full-stack-dev` per phase**, one after another (never two at once).
  An agent's every call re-sends its whole context, so a phase that ends small is the cheap one. Split
  the step where it splits naturally:
  1. one build phase per layer the step touches (e.g. core and its tests, then Room); a one-layer step is
     one build phase;
  2. a **UI step is three phases**: (a) state, rules and ViewModel with their tests; (b) the screen and
     navigation with their Compose tests; (c) the goldens: record the new ones, view each, and report
     what each shows (in slice E, one "screen and goldens" phase still reached 250–330k);
  3. a **docs phase** last (Sonnet `medium`), briefed with `git diff --stat` and the build phases' notes
     for the docs (each build phase reports them).

  Each phase starts from the worktree's state; it doesn't need the earlier agent's context.
- Use the tier's `model` and `effort` for build phases. Brief each phase with only:
  - the worktree path and **its phase** (what to build, and what is left for later phases);
  - the plan step and decision **section names** to read (not their text, unless short);
  - the digest parts to read (`docs/learnings/DIGEST.md` says which fit the work);
  - decisions already made that the plan doesn't record, including earlier phases' reported decisions;
  - this PR's traps (from the step, the digest and earlier reviews);
  - what to stop and ask about (re-recording an existing golden, the emulator, a plan gap).

  Its agent file already carries the reading budget, commands, phase rules, evidence rules and self-review
  list, so don't repeat them.
- If it stops on a usage limit: wait for the reset, then check `git status`, `git diff` and the
  `/tmp/pft-briefs/*.done` files in its worktree, and brief a **fresh** agent with the exact state (resuming
  the loaded one re-sends its whole context). To test whether the limit has lifted, spawn a tiny Sonnet
  `general-purpose` agent that replies "OK".

## 3. Review
- **T3:** spawn a fresh `code-reviewer` on **Opus `high`**, briefed with the worktree, the base
  (`git status` for new files, which are untracked until committed, and `git diff origin/<base>`), the
  plan step and decision section names, and this
  PR's traps. It reads the diff with a small context of its own; you act on its report. Read yourself
  only the parts its findings point to.
- **T1 and T2:** review it yourself. Read the diff and the tests against the plan's Red list, and go
  through every item under "Findings that recur" in `.claude/agents/code-reviewer.md`. **Check the code,
  not the report.**
- Goldens: read the `_compare.png` of any changed existing golden before approving a re-record. For new
  goldens, rely on the goldens phase's report and open only those whose description doesn't match the
  test name or the plan (each image stays in your context for the rest of the session).
- Send fixes as numbered blocker, should-fix and nit items, each saying exactly what to change and naming
  the files and tests. Send them to the agent that built that part (`SendMessage`) only while it is
  small: once its hand-back shows more than about 150 tool uses or 200k tokens, brief a **fresh** agent
  with the findings as a fix round instead (its phase rules cover that). Escalate the step to Opus if the
  same item is missed twice (§8).

## 4. Verify, then ask
- Run `graphify update .` first, so the tree you check is the tree you will commit.
- Clear the test outputs (`cleanTestDebugUnitTest cleanTestReleaseUnitTest :core:<m>:cleanTest`), then run
  `python3 -I tools/agent/runner.py start <worktree> check-<tag> check --no-build-cache` (Bash timeout
  600000; `runner.py wait check-<tag>` if it says still running), so every test really runs. Take the
  counts from its summary. Never wait with `sleep` or by watching a log. A pass stamps this exact tree, so
  the pre-push hook skips its own `check` when the commits end on it.
- For an emulator walk-through, use `bash tools/agent/ui.sh list` and `ui.sh tap <text>`, never a raw
  `uiautomator` dump.
- Report to the owner:
  - what was built;
  - findings and how each was resolved;
  - the counts;
  - the APK delta if measured;
  - the proposed commit split.

  **Ask before committing.**

## 5. On the owner's go-ahead: hand shipping to a fresh agent
- Write two files in `/tmp/pft-briefs/`:
  - `ship-<id>.md`, the commit plan: for each commit, in order, its files (paths or globs), an imperative
    subject and a why-body. Order: events and validators; core; shared blocks; the feature; navigation;
    docs; graph refresh. Before splitting, grep each commit's files (including `*Samples.kt`) for
    references to later commits.
  - `pr-<id>.md`, the PR body from `.github/pull_request_template.md`, every box ticked or explained. Say
    who reviewed the diff (you, or the Opus `code-reviewer`), and list what was fixed and what was
    accepted. Leave the security review summary for the ship agent to fill in.
- Spawn **one** fresh `general-purpose` agent on **Sonnet `medium`** to ship. Brief it with: the worktree,
  the base, the two files, the commit identity and the push route from your memory, and these steps:
  1. make the commits exactly as planned (never `--no-verify`, never `git add -f`); stop and report if a
     hook fails or a file is left over;
  2. check the middle commits: `bash tools/agent/check-commits.sh <tmp-worktree> <tag> <sha>…` with
     `run_in_background`, in a temporary detached worktree that it removes afterwards (the last code
     commit has the same code as HEAD);
  3. meanwhile, the security review: `/security-review` reads the root checkout, so review
     `git diff origin/<base>...HEAD` against `docs/TECHNICAL.md` §5 and write the findings into the PR
     body; stop and report any High or Medium finding instead of opening the PR;
  4. push with `run_in_background` (the pre-push hook skips `check` when step 4's check passed on exactly
     the pushed tree); confirm with `git ls-remote`;
  5. open the PR into `<base>` from `pr-<id>.md`; **never merge**; report the link.
- Run `python3 -I tools/agent/usage_report.py --pr <id>` from the checkout this session started in (a slice
  worktree cut before the script landed doesn't have it), and give the owner its row with the PR link. Name
  the next PR and its tier. Then **end the session**.

## After the owner merges (start of the next session, or when told)
- Remove the merged PR's worktree and local branch, after confirming nothing is uncommitted or unpushed.
- `git branch -d` compares against the root's `main` and refuses, so confirm with
  `git merge-base --is-ancestor <branch> origin/<base>`, then use `git branch -D`.

$ARGUMENTS
