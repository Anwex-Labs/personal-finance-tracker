# Learnings digest

Standing rules and gotchas distilled from the learnings log, split by topic so an agent reads only the parts its work touches; read these instead of the log. The full log is `docs/learnings/README.md`; each bullet ends with its source entry's date, and `grep -n '^### <date>' docs/learnings/README.md` finds the detail.

## Which parts to read

- **Every code PR:** `process.md` and `testing.md`.
- **Plus, by what the step touches:** `compose-ui.md` and `forms-and-lists.md` for screens; `data-and-core.md` for core modules, Room or migrations; `build.md` for Gradle, dependencies or the APK.
- A brief names the parts; read others only when a question leads there.

| Part | What it covers | Size |
|---|---|---|
| [`digest/testing.md`](digest/testing.md) | Robolectric and Compose tests, the hang, proving tests bite, goldens | 18 KB |
| [`digest/compose-ui.md`](digest/compose-ui.md) | the design system, theming, accessibility and TalkBack | 11 KB |
| [`digest/forms-and-lists.md`](digest/forms-and-lists.md) | form state and the save shape, lists, tabs, navigation | 10 KB |
| [`digest/data-and-core.md`](digest/data-and-core.md) | Room, migrations, SQLCipher, core and ledger rules, logging and privacy | 16 KB |
| [`digest/build.md`](digest/build.md) | Gradle, detekt, ktlint, dependencies, APK size and release shrink | 12 KB |
| [`digest/process.md`](digest/process.md) | git, commits, worktrees, docs and plans | 3 KB |

## Keeping it current

A learnings entry that adds or changes a standing rule also updates the matching part in the same commit. Keep each part under the 48 KB whole-read limit (`tools/agent/guard.py`); when a part nears it, split it or retire bullets that a script, hook or test now enforces.
