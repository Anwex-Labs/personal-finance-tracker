# Learnings digest: Process

Part of the digest (`docs/learnings/DIGEST.md` is the index). Each bullet ends with its source entry's date: `grep -n '^### <date>' docs/learnings/README.md` finds the detail.

## Git, commits and worktrees
- A git hook in a linked worktree exports `GIT_DIR`: a test or script that runs git on a throwaway repository must clear inherited `GIT_*` variables, or it acts on the real repository (it once staged a test's files into a worktree's index); the pre-push hook also exports `PRE_COMMIT_TO_REF` when pushing an existing branch, which `runner.py prepush` reads, so clear `PRE_COMMIT_*` too (a new branch's first push hides this) [2026-12-07]
- One worktree per session, folder named `personal-finance-tracker` (graphify titles the report after it); run `git branch --show-current` before committing; never check out, reset or commit in the root checkout; pass the worktree path to every spawned agent; `git worktree remove` after the push [2026-10-29]
- Slice branches are `feat/<feature>-<slice>` (a ref cannot be a branch and a directory); PRs go into `feat/<feature>`; DS6 slices `feat/m1a-foundation-ds6<x>-<slug>` [2026-10-28, 2026-10-30]
- Each commit is green on its own; verify middle commits in a detached worktree (cold build, see hang above); to split one new file across commits, generate the earlier version with a script that asserts removed symbols are gone, commit, copy the final back and confirm it is byte-identical [2026-11-14]
- A change that moves pixels also needs a pixels-neutral first step when possible (add the font/option first, flip the default and re-record goldens in one commit); a slice that only adds an option can leave every golden alone (`git diff --stat` on `app/src/test/screenshots` empty proves it) [2026-10-30, 2026-10-31]
- graphify: commit only `graph.json` and `GRAPH_REPORT.md`; hooks call `$HOME/.local/bin/graphify`; `graphify update .` refreshes code nodes only, `/graphify . --update` for docs [2026-10-28]
- Push with SSH keepalives (`GIT_SSH_COMMAND="ssh -o ServerAliveInterval=20 -o ServerAliveCountMax=60"`): the pre-push `check` outlasts GitHub's idle timeout; confirm with `git ls-remote`, never `--no-verify` [2026-11-30]
- GitHub SSH reset on 22 and 443 but HTTPS works: fetch with `git -c credential.helper= -c "http.extraHeader=Authorization: Basic $(printf 'x-access-token:%s' "$(gh auth token)" | base64)" fetch https://github.com/<owner>/<repo>.git '+refs/heads/<b>:refs/remotes/origin/<b>'` (never print the token) [2026-12-06]
- Plan ordering decision: encryption stays in the foundation slice (PRD §12 decision 34) [2026-11-03]

## Docs and process
- Every issue is titled `PFT-<slice letter><step>: …` (`PFT-M` for work in no slice), branches carry the code in lowercase, and a bare issue number is never written: `PFT-M1 (#47)`. Rule: `CLAUDE.md` §6; letters: PRD §6.4 [2026-12-27]
- A plan's open questions close at approval: record a deferred owner ask as an `R-n` row in PRD §6.2 naming its slice; always write "roadmap R-n" (PRD also has recurring R-4/R-5) [2026-11-01, 2026-11-10]
- Cross-cutting improvement phases are P-n rows in PRD §6.3; a phase is planned by its own architect plan, and §6.2 items that move into it are marked, not deleted [2026-12-25]
- When a deferred human check is done, update every place that deferred it (design doc, module README, the learnings entry, the plan's pending row) in the same change [2026-11-03]
- Decisions log is PRD §12 (§16 is delivery constraints); amend plan text rather than replace it when later plans are deltas to it [2026-11-03, 2026-11-10]
- Design checks for look and feel: render an HTML mockup in headless Chrome and show the owner screenshots before writing plan text; verify font facts from the file (cmap/GSUB/fvar/hmtx), never assume; compute hues, don't assume them [2026-10-29, 2026-10-30]
- Before the first PR of a slice whose plan predates the last slice's merge, check its steps against `main` (named classes, constructors, new errors, detekt function counts) and record the drift in the plan first [2026-11-18]
- Emulator walk-through of a date-driven feature: `adb root` before `date` works (shell uid is refused), and the foreground catch-up only runs after the app has been stopped for about 700 ms, so wait about 3 s between Home and `am start`; read each doc's date and status wording from the app's tree (it writes "Due Nov 5", "Needs review"), not from the plan [2026-12-14]
- Integration PR stale-doc grep: search each README and feature doc for "yet", "later", "arrive" and "so far" (F-final found "No screen uses them yet" two slices old); run `ui.sh` with `bash`, and tap a tab by coordinates when a header "More options" also matches [2026-12-20]
