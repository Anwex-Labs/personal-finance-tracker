# tools/agent

## Purpose
Tooling that keeps Claude Code sessions and agents within the owner's Pro-plan usage budget and safe
from the known Robolectric hang (CLAUDE.md §8). Every tool call re-sends an agent's whole context, so the
tools here turn multi-call routines (start a run, watch its log, grep the XML; make a mutant, run, revert)
into one call that prints only what the agent needs.

## Responsibilities & boundaries
- `guard.py`: a PreToolUse hook (wired in `.claude/settings.json` for `Read` and `Bash`). It refuses:
  - a whole read of a text file over 48 KB, by Read without offset/limit or by a `cat` whose output is
    neither piped nor redirected (read by section instead; for the learnings, `docs/learnings/DIGEST.md`);
  - a Gradle run that runs tests (`check`, `test`, `test*UnitTest`, Roborazzi record, verify or compare),
    in the foreground or the background: use `runner.py`;
  - a foreground `sleep` of 5 s or more (waiting by polling): use `runner.py wait` or `run_in_background`;
  - a Bash command that writes into a `check-passed` stamp directory.

  Exit code 2 blocks the call and shows the reason to the agent. It is a usage guard, not a security
  control, so unreadable input fails open.
- `runner.py`: runs Gradle for agents.
  - `start <worktree> <tag> [--wait S] <gradle args…>` runs Gradle detached (it outlives the tool call),
    waits up to 540 s, and prints the JUnit counts and each failing test with its first message line.
    Exit 124 means still running: `wait <tag> [--seconds S]` picks it up. Give the Bash call a 600000 ms
    timeout.
  - `mutate <worktree> <tag> --file F --find T --replace T [--wait S] -- <gradle args…>` replaces text that
    occurs exactly once in F (inside the worktree), runs the tests detached, and always restores F. Exit 0
    KILLED (with the failing assertion), 1 SURVIVED, 3 NO TESTS RAN (the mutant did not build: not
    evidence), 4 the file could not be restored byte for byte.
  - `run <worktree> <tag> <gradle args…>` is the blocking core both use: at an `AppNotIdleException` it
    kills only its own Gradle client (never the daemon) and reruns, up to 3 attempts.
  - `prepush` is the pre-push hook's `check` (`.pre-commit-config.yaml`, `tests-gradle`).
- **Check stamps.** After an exit-0 `check` whose other arguments are only `--no-build-cache`,
  `--rerun-tasks`, `--offline` or `--no-daemon`, and whose working tree (tracked and untracked, ignores
  respected, hashed in a temporary index) did not change during the run, `runner.py` writes
  `$PFT_LOG_DIR/check-passed/<tree hash>`. `prepush` skips Gradle when the pushed ref's tree has a stamp,
  so a push right after the orchestrator's full check does not run the same 7-minute check again. Any
  other tree runs `check` as before. The stamps are a local convenience on the owner's machine: the guard
  refuses Bash writes there and `.claude/settings.json` denies Write and Edit there, so an agent cannot
  forge one.
- `check-retry.sh <worktree> <tag> [gradle args]`: `runner.py run` for `check` (logs
  `check-<tag>-<n>.log`); used by `check-commits.sh`.
- `check-commits.sh <worktree> <tag> <sha>…`: checks each commit in turn with `check-retry.sh`, in a
  temporary detached worktree. Run it with `run_in_background`.
- `ui_text.py` and `ui.sh`: emulator walk-throughs through the accessibility tree (screenshots are black
  under `FLAG_SECURE`). `ui.sh list` prints one line per labelled node (bounds, `[C]` if clickable, text);
  `ui.sh tap <text> [n]` taps the nth match. A raw dump is about 30 KB; never read it whole.
- `usage_report.py [--pr ID] [--since YYYY-MM-DD] [--match NAME] [--projects DIR]`: per-PR token use read
  from Claude Code's local transcripts (`~/.claude/projects`, folders whose name contains the repository's
  folder name). One row per `/orchestrate-pr` session (total, orchestrator, sub-agents, their count, turns
  and peak contexts, polls, runner and mutate calls, main model), then totals per day and per model. Each
  message is counted once: a transcript repeats a message's usage on every content-block line. It prints
  only numbers, dates, model names and a PR id that passes a strict pattern, never message text. It reads
  the transcripts and writes nothing.
- Not part of the Gradle build, and not shipped.

## Public interface
The hook's stdin/exit-code contract (Claude Code hooks), and the command lines above.

## Data it owns
None in the repo. The runner writes to `$PFT_LOG_DIR` (default `/tmp/pft-briefs`): `<tag>-<n>.log` per
attempt, `<tag>.out` (a detached job's own output), `<tag>.done` (exit code and summary), mutation specs,
and the `check-passed/` stamps. `ui.sh` writes `ui.xml` there.

## Configuration
- `MAX_WHOLE_READ_BYTES` (48,000), `MIN_REFUSED_SLEEP_SECONDS` (5) and the exempt suffixes (images, PDF)
  are constants in `guard.py`; `DEFAULT_WAIT_SECONDS` (540, under the Bash tool's 10-minute cap),
  `ATTEMPTS` (3) and `STAMPABLE_FLAGS` are constants in `runner.py`. They are static, so they live in code,
  not in the database or env.
- Environment: `PFT_LOG_DIR` (where logs and stamps go); `PFT_POLL_SECONDS` (5) and
  `PFT_HANG_PAUSE_SECONDS` (10), how often the runner looks for a hang and how long it pauses before a
  rerun (the tests set both near 0); `ADB` for `ui.sh`.

## Dependencies
Python 3.9+ standard library (the system python on the owner's Mac), bash, git, and adb for `ui.sh`.
`usage_report.py` depends on the transcript format of Claude Code (JSON lines with `message.id`, `usage`,
`model` and `timestamp`); a format change shows up as an empty or zero report, not wrong figures.

## How to run & test
`python3 -I -m unittest discover -s tools/agent`. This also runs in the pre-push hook
(`tests-agent-guard`). `test_runner.py` drives each command against a throwaway git repository with a
fake `gradlew` (pass, fail, hang once, slow, no build, a tracked file changed mid-run); no real Gradle runs.
`test_usage_report.py` builds a fake projects folder (repeated message lines, sub-agents, another
repository, an unsafe label, a private message) and checks the figures and that no message text is printed.
