# Personal Finance Tracker

A private, offline-first Android app for tracking a household's expenses, budgets, loans (EMIs) and goals. It logs transactions automatically from SMS and email, parsed on-device, with local encrypted SQLite storage. Personal use for two people; accuracy, integrity, privacy and security come first.

**Status:** Slices A, B, C, D, E, F and G of M1a are complete: daily manual entry, budgets, recurring entries, loans and goals work. Built: the Gradle skeleton and quality gates, `core/money`, the `core/ledger` foundations (ids, identity, audit trail, `AuditedWriter`), the Room database (schema v11) with its core adapters, SQLCipher encryption with a Keystore-wrapped key and a pre-migration backup, the design system and the Cobalt look, first-run setup, the reference data (accounts, categories with sub-categories, and tags, each with its list, form and picker), and transactions: add and edit with an items editor, transfers written as a pair, delete with Undo, Mark verified, a detail screen with its audit history, full-text search, filters and sort, account balances, and an amount keypad, and budgets: weekly, monthly, yearly, custom-range and no-period budgets that count either automatically (the whole ledger, or chosen categories and tags) or only the transactions you assign on the transaction form, with a progress bar, an alert level, a daily pace, past periods, a history of limit changes, and up to six budgets pinned to a card pager on Home, and recurring rules and subscriptions: a rule repeats daily, weekly, monthly or yearly (the 31st and 29 February keep their anchor), with an end date or a count, and either adds each date by itself or asks you first (confirm, adjust the amount or date, skip, or confirm early), can be paused, resumed (the dates inside a pause are recorded as skipped), cancelled, deleted and restored, keeps a history, and shows on Home as an Upcoming section, and loans and EMIs: a loan records the lender, the EMI, the tenure and the EMIs already paid, shows progress (EMIs paid, EMIs left, the amount still to pay), and can carry an EMI schedule that asks you first or adds each EMI by itself (a first EMI on the 29th to 31st keeps its day). Each EMI links to its loan, an expense can be linked to or unlinked from a loan by hand, and a card purchase can be converted to an EMI, which takes it out of spending, budgets and the account balance while its EMIs count. A loan is edited, closed, reopened, deleted with Undo, and keeps a history; the Recurring screens show an EMI rule with an EMI badge and manage it from the loan, and goals: a savings target with an optional date and an amount already saved, which any income, expense or transfer can be added to from its detail (a transfer counts once, a purchase converted to an EMI never), with progress, the unverified share, the amount needed a month, archive, delete with Undo and a history. The app opens to a Home dashboard on a tab bar (Home, Transactions, Budgets, Accounts, More). The database (`pft.db`) is SQLCipher-encrypted, and its key is wrapped by the Android Keystore. Slice H has started: the app is locked behind the phone's biometric or screen lock (so the phone needs a screen lock to open it). The lock's "Lock after" time is chosen under More, then Settings. A transaction can be added without unlocking (quick add), from the app icon's shortcut or the lock screen. Not built yet: diagnostics, the release build, the Cashew import, SMS and email capture. Current milestone: M1a (core ledger); next are slices H (app lock, diagnostics and the release build) and I (Cashew import).

| Read | For |
|---|---|
| [docs/PRD.md](docs/PRD.md) | What we are building, decisions, open questions |
| [docs/TECHNICAL.md](docs/TECHNICAL.md) | Engineering rules: graphify, no secrets in the repo, starter kit, security review |
| [CLAUDE.md](CLAUDE.md) | Development constitution for agents and humans |
| [docs/guides/local-setup.md](docs/guides/local-setup.md) | Set up your machine |
| [docs/guides/collecting-sample-messages.md](docs/guides/collecting-sample-messages.md) | Export and redact sample SMS/email |
| [docs/research/indian-bank-sms.md](docs/research/indian-bank-sms.md) | Bank SMS format research |

**Issue codes.** Every issue is titled `PFT-<slice letter><step>: …` (for example `PFT-H4: …`); `PFT-M` is maintenance. Branch names carry the code in lowercase. The rule is in [CLAUDE.md](CLAUDE.md) §6 and the letters are in [docs/PRD.md](docs/PRD.md) §6.4.

**Module map:**

| Path | What |
|---|---|
| `app/` | Thin Android layer (Compose, encrypted Room database and core adapters, Keystore-wrapped key). See [app/README.md](app/README.md) |
| `core/money/` | Pure Kotlin integer-paise money: `Paise`, strict `PaiseParser`, Indian-grouping `PaiseFormat`. See [core/money/README.md](core/money/README.md) |
| `core/ledger/` | Pure Kotlin ledger: UUIDv7 ids, identity, the audit trail and `AuditedWriter`, `TransactionRunner`, validation, runtime settings, accounts, categories, tags, transactions (with items and transfers) and their reads, loans (`LoanService`, `LoanLinks`, `LoanProgress`, `LoanOverview`), goals (`GoalService`, `GoalLinks`, `GoalProgress`, `GoalOverview`), plus shared test fixtures. See [core/ledger/README.md](core/ledger/README.md) |
| `core/budget/` | Pure Kotlin budget logic: period maths, the budget model with dated limit revisions, `BudgetService` (lifecycle and Home pins), counting, progress and daily pace (`BudgetProgressService`). See [core/budget/README.md](core/budget/README.md) |
| `core/recurring/` | Pure Kotlin recurring rules and subscriptions: the schedule and occurrence engine, the rule and occurrence models, `RecurringService`, `RecurringCatchUp` (catch-up, confirm, skip), `RecurringOverview` and the EMI schedule (`EmiRuleWriter`, `LoanScheduleService`); the Room tables (schema v10) and the screens live in `app`. See [core/recurring/README.md](core/recurring/README.md) |
| `core/<module>/` | Further pure-Kotlin modules are added by their slices |
| `build-logic/` | Convention plugins `pft.kotlin-core` and `pft.lint`. See [build-logic/README.md](build-logic/README.md) |
| `tools/redact/` | Local redaction tool (Python) |
| `tools/material-symbols/` | Importer for the Material Symbols drawables (Python; see `docs/architecture/design-system.md`, "Adding an icon") |
| `tools/release/` | Release smoke for a signed APK (Python). See [tools/release/README.md](tools/release/README.md) |
| `tools/agent/` | Claude Code agent tooling: the usage-budget hook `guard.py`, the one-call Gradle runner `runner.py` (tests, mutations, the pre-push check), the hang-safe `check-retry.sh` / `check-commits.sh`, `ui.sh` for emulator walk-throughs, and `usage_report.py` for per-PR token use (see `CLAUDE.md` §8) |
| `fixtures/` | Reviewed, redacted samples only (planned) |

**Build and test** (JDK 17 and the Android SDK from [local setup](docs/guides/local-setup.md); `ANDROID_HOME` must be set):

```bash
./gradlew ktlintFormat detekt     # format + lint (pre-commit hook)
./gradlew check                   # tests, Android lint, ktlint, detekt, 90% coverage floor on core (pre-push hook)
./gradlew :app:assembleDebug      # debug APK
./gradlew :app:assembleRelease    # minified (R8), unsigned release APK (arm64-v8a only); `check` also runs :app:verifyReleaseShrink
./gradlew :app:assembleRelease -Ppft.signRelease=true --no-configuration-cache  # signed release APK; see docs/guides/release.md
python3 -I tools/release/smoke.py --apk app/build/outputs/apk/release/app-release.apk --serial emulator-5554  # smoke a signed release (clears that device's logcat)
./gradlew :app:recordRoborazziDebug  # re-record screenshot goldens after a deliberate visual change (`check` verifies them)
ANDROID_SERIAL=emulator-5554 ./gradlew :app:connectedDebugAndroidTest  # instrumented tests (SQLCipher, Keystore) on the pft35 emulator; not part of `check`
./gradlew dependencyCheckAggregate  # vulnerability gate on shipped code; needs NVD_API_KEY, OSSINDEX_USERNAME, OSSINDEX_TOKEN (PR security step)
./gradlew dependencyCheckAggregate -PscanAll  # report-only scan of all build/test tooling (PR security step)
```

Architecture: [docs/architecture/overview.md](docs/architecture/overview.md), [docs/architecture/code-structure.md](docs/architecture/code-structure.md), [docs/architecture/data-model.md](docs/architecture/data-model.md).

**Privacy:** raw SMS/email exports and unreviewed redaction output must never be committed. `.gitignore` blocks them.
