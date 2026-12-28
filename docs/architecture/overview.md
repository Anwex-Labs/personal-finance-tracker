# Architecture overview

How Personal Finance Tracker is put together. Status: **M1a, slice A5f** (the app opens to first-run Setup and then Home through the navigation host, on top of the app container that opens the encrypted database off the main thread,
the Room implementations of the core boundary encrypted with SQLCipher under a Keystore-wrapped key, the A3 ledger
foundations, the A1 skeleton and the DS tokens; see [persistence-and-security.md](persistence-and-security.md)).
This file is refined as each slice lands (next: A-final, then slice B, accounts and categories). Rules live in
`CLAUDE.md` §3 and `docs/TECHNICAL.md` §6; the M1a plan is
`docs/plans/2026-10-28-m1a-core-ledger.md`.

## Shape

A single Android application with no server. Business logic lives in pure Kotlin/JVM `core`
modules that have **no Android imports**, so they build and test on a plain JVM in seconds; the
`app` module is the thin Android layer on top.

```
                 +-----------------------------+
                 |  :app  (Android)            |  Compose UI, ViewModels, Room/SQLCipher
                 |  dev.imagh.pft.app          |  repositories, Keystore, app lock, SafeLog
                 +--------------+--------------+
                                | depends on (never the reverse)
        +-----------+-----------+-----------+
        v           v           v           v
  :core:money   :core:ledger  :core:budget  :core:recurring     (pure Kotlin/JVM)
        ^           ^  ^           |             |
        +-----------+  +-----------+-------------+
          money <- ledger <- {budget, recurring}
```

`:app`, `:core:money`, `:core:ledger`, `:core:budget` and `:core:recurring` exist today. `app` depends on
all of them; `budget` and `recurring` each depend only on `ledger` (through it, `money`), never on each
other. `recurring` so far holds the schedule and the occurrence engine (slice E step E1b). There
is no `core/shared` package yet; promote shared code to it the day a module that must not depend
on `ledger` needs it (likely parsing in M1b).

## Call flow

UI (Compose) → ViewModel → core service → repository (Room dao) → db. Each layer calls only the
one below: no UI reaching into a dao, no data access in a core service, no business logic in a dao
or a composable.

## Startup

```
MainActivity.onCreate       FLAG_SECURE first, then edge-to-edge, then setContent { PftTheme { PftRoot(app.container, app.authenticator) } }
PftRoot                     LaunchViewModel(container).state : StateFlow<LaunchState>
  Opening                   nothing drawn (window background = canvas, so no flash)
  KeyUnavailable(reason)    DataUnavailableScreen, Code: <reason>
  IdentityCorrupt           DataUnavailableScreen, Code: IDENTITY_CORRUPT
  StartFailed(code)         DataUnavailableScreen, Code: <code> (BACKUP_FAILED, DATABASE_UNOPENABLE, START_FAILED)
  Ready(services, hasIdentity, lock)   LockGate: LockScreen until unlocked, then PftNavHost: start = MAIN if hasIdentity else SETUP
    SETUP                   SetupRoute -> on done: navigate MAIN, popUpTo(SETUP) inclusive (Back on Home leaves the app)
    MAIN                    nested graph; the floating PftTabBar shows on its three tab roots only
      home_tab              HOME (HomeRoute: greeting header + placeholder; debug adds the dev/catalog route)
      accounts_tab          ACCOUNTS (the tab root), ACCOUNT_EDIT
      more_tab              MORE (the tab root: attribution subtitle, Categories, Tags), CATEGORIES, CATEGORY_EDIT, TAGS, TAG_EDIT
AppContainer.open()         once, on Dispatchers.IO, shared by every caller -> AppStart.Ready(AppServices, catchUpRuns, AppLock) | KeyUnavailable
```

`AppContainer` owns *when* the database opens, `AppServices` owns *what* is built on the open database (the
production wiring of the core services over Room; the test kit `RoomTestKit` builds the same class). Nothing opens
in a constructor, and the main thread never waits for the database. Details: [persistence-and-security.md](persistence-and-security.md)
and `app/README.md` "`di` and startup".

### Quick add, the second entry (PFT-H1d)

```
launcher shortcut, or the lock screen's "Add transaction"  ->  QuickAddActivity (not exported, own task)
  onCreate     FLAG_SECURE first, then setContent { QuickAddRoot(app.container) }
  onStart      container.lockNow()  synchronous; the process lifecycle's start comes after onStart returns
  Ready        lock() at each resume, then TransactionEditRoute (create only, account names only); never PftNavHost
```

It shares the container, so there is one open and one `AppLock`. The write goes the usual way (ViewModel, core
service, repository), so it is audited and attributed. It never unlocks and never starts catch-up.

### Foreground catch-up (E4a, gated on the lock in PFT-H1b)

Recurring rules generate their transactions through core's `RecurringCatchUp.catchUp(today, zone)`. The only
caller is `app/.../recurring/ForegroundCatchUp`, and the only caller of its `start()` is the app lock: `AppLock` is
the `ProcessLifecycleOwner` observer (registered by `AppContainer` through the `attachLock` seam once the database is
open; tests pass their own) and starts catch-up only while the app is in the foreground **and unlocked**: after an
unlock, and at each return that stays unlocked. It runs on the container's IO scope. It skips a run when there is no
identity yet or one is already in flight (single-flight, `Mutex.tryLock`), so it is the app's only background writer
and never overlaps itself; the unique `(rule, due date)` index and deterministic ids remain the backstop. It logs
counts and a duration only.

**Why core still has no `Flow`** (slice C question 1, resolved here): the trigger exposes `runs: StateFlow<Int>`,
which ticks after a run that wrote something. Home and the Recurring screen collect it and reload through their
ViewModels, as they already do on resume. Core stays plain suspend functions; no reactive layer is added to it.

### Navigation model (Cobalt K7)

One `NavHost` in `PftNavHost` over nested graphs: the root graph holds `SETUP` and `MAIN`; `MAIN` holds one
graph per tab (`home_tab`, `transactions_tab`, `budgets_tab`, `accounts_tab`, `more_tab`), each starting on its root
screen and holding its own forms. The tabs and their order are `TAB_ORDER` (`ui/nav/Tab.kt`); the M1a end state is
Home, Transactions, Budgets, Accounts, More, and the bar has had all five since slice D's Budgets tab (D4b, icon
`donut_small`): each was an insert into that list, never a move. The Budgets tab's graph (`ui/nav/BudgetRoutes.kt`)
holds the list now and gains the budget form and detail in D4c and D4d; the detail will open the transaction detail,
a direct child of `MAIN`.

- **Switching.** A tap on the bar navigates to the tab's graph with `popUpTo(HOME) { saveState = true }`,
  `launchSingleTop` and `restoreState`, so each tab keeps its own stack. A tap on the active tab pops it to
  its root. `NavController.selectTab` is the one function that does both.
- **Back.** Home is the base of every switch, so Back on Accounts or More goes to Home and Back on Home
  leaves the app. Setup is popped off the stack when it finishes and is never behind Home.
- **The bar.** Drawn by the host over the graph, only while the current destination is a tab root (so never
  on Setup, forms, or the lists under More). The host measures it and passes its size to the screens through
  `LocalTabBarClearance` (`ui/common`), which tab-root lists add as bottom space.
- **Unchanged.** String routes (Navigation 2.8.9), no deep links, nav arguments are untrusted ids checked in
  the ViewModels, and the "no longer exists" flags still cross a pop through the previous entry's
  `savedStateHandle`. `DataUnavailableScreen` is outside the host (`PftRoot`).

### Call flow example: first-run Setup

```
SetupScreen (stateless)  --onContinue-->  SetupViewModel.submit()          UI -> ViewModel
  validates both FieldStates with core's Validation.requireName            (core's rule, no copy)
  saving = true, then viewModelScope.launch:
    IdentityService.initialise(name, label)                                ViewModel -> core service
      RoomTransactionRunner.inTransaction {                                core service -> repository (Room dao)
        insert user; insert device; put current_device_id; 3 x audit }     -> SQLCipher database
    SafeLog.event(SetupCompleted)                                          no fields: no name reaches a log
  done = true  -->  SetupRoute.onDone  -->  navController.navigate(HOME)   Home reads identity.requireIdentity()
```

The composable calls no dao and the ViewModel holds no SQL: each layer talks only to the one below.

### Call flow example: create an account (B2b)

```
AccountEditScreen (stateless)  --Save-->  AccountEditViewModel.submit()    UI -> ViewModel
  checks every field with core's rules (requireName, requireMaskedIdentifier,
  requireOptionalName) and the amount rule (PaiseParser through checkAmount);
  the balance sign comes from the type (Credit card: negated); saving = true, then viewModelScope.launch:
    AccountService.create(AccountDraft)                                    ViewModel -> core service (validates again)
      AuditedWriter.create(accountRepository, AccountId(ids.next()))       core service -> audited write path
        RoomTransactionRunner.inTransaction {                              -> repository (Room dao)
          RoomAccountRepository.insert; AuditRecorder.record(CREATE) }     -> SQLCipher database
  saved = true  -->  AccountEditRoute.onDone  -->  navController.popBackStack()
AccountsRoute resumes  -->  LifecycleResumeEffect  -->  AccountsViewModel.reload()  -->  AccountService.lists()
```

A failure anywhere in the transaction rolls the row back with its audit entry (INT-4); the ViewModel keeps the
typed text, shows a fixed message and logs only `entity_save_failed kind=ACCOUNT`.

## The core/app boundary

`core` defines the persistence contracts; `app` implements them with Room (built in A4a; tables and
conventions in [data-model.md](data-model.md)). These are the
only swap-boundary interfaces in M1a (CLAUDE.md abstraction bar). `:core:ledger` defines:

| Interface | Role | Room implementation (`dev.imagh.pft.app.data`) |
|---|---|---|
| `TransactionRunner` | `inTransaction { }`: the write and its audit entry commit or roll back together (INT-4) | `RoomTransactionRunner` over `withTransaction` |
| `AuditLog` | insert-only audit trail (INT-2); immutability also enforced by DB triggers | `RoomAuditLog` |
| `EntityRepository<T, Id>` | `get`, `getLive`, `insert`, `update`; extended by every entity's repository | `RoomEntityRepository` base |
| `IdentityRepository` | users and devices | `RoomIdentityRepository` |
| `AppSettingsRepository` | runtime settings | `RoomAppSettingsRepository` |

One interface sits on the boundary **between two core modules** instead of between core and `app`: the
ledger's `AssignableBudgets` port (slice D, plan BD14 and BD16). A transaction may be assigned to budgets, so the
transaction save must refuse a deleted, archived, unknown or scope-counted budget inside its own atomic, audited
write, but `:core:ledger` must not depend on `:core:budget` (`money <- ledger <- budget`). The port inverts the
dependency: `:core:ledger` defines the one-method interface, `TransactionLines` asks it about the **added** budget
ids, and `:core:budget`'s `BudgetAssignmentCheck` implements it; `AppServices` wires the two. Its second
implementation is the in-memory fake in the ledger's test fixtures.

Core tests use in-memory fakes of all of these (`:core:ledger` test fixtures); the in-memory runner
snapshots and restores its state when a block throws, so atomicity is testable on a plain JVM.

## The audited write path

Every ledger entity (account, transaction, ...) is written through `AuditedWriter`, never by calling
a repository and the audit log separately:

```
service rule check -> AuditedWriter.create/update/delete/restore/archive
                        -> runner.inTransaction {
                             identity.requireIdentity()          // attribution (fails closed)
                             repository.insert/update(entity)    // meta stamped by the writer
                             recorder.record(AuditDiff.diff(old, new))   // same transaction
                           }
```

A no-op edit (no audited field changed) writes nothing. Deletes are tombstones (INT-3). Each
entity composes `EntityMeta` and implements `LedgerEntity`/`Auditable`; its service holds only its
own rules (the reuse-by-layer table is in `docs/architecture/code-structure.md`). First-run setup
(`IdentityService`) and runtime settings (`SettingsService`) are audited through the same
`AuditRecorder`, since they carry no `EntityMeta`.

A transaction (`ledger_transaction`) holds only the payment facts; its classification (category, tags, note) lives on its lines (`transaction_line`, tags in the join table `transaction_line_tag`), and the live lines always add up to its amount, which core checks before commit (`data-model.md`, version 5).

A transaction can also be a contribution to a savings goal (`ledger_transaction.goal_id`). `GoalLinks` (core, `goal`) is
the only writer of that link: one audited update of that field, on a transfer's incoming leg so it counts once, never on
a purchase converted to an EMI (`data-model.md`, version 11). No screen calls it yet.

## Build and quality gates

| Concern | Choice |
|---|---|
| Build | Gradle 8.10.2 wrapper (checksum-pinned), AGP 8.7.3, Kotlin 2.1.0, JDK 17 via `gradle/gradle-daemon-jvm.properties` |
| Shared build logic | included build `build-logic/` with the `pft.kotlin-core` and `pft.lint` plugins (see `build-logic/README.md`) |
| Pinned versions | `gradle/libs.versions.toml` (single catalog, also read by build-logic) |
| Supply chain | `gradle.lockfile` per project (root, `app`, each core module, `build-logic`) plus `buildscript-gradle.lockfile` (dependency locking), `gradle/verification-metadata.xml` (sha256), OWASP dependency-check on demand (`dependencyCheckAggregate`, not in `check`) |
| On commit | `./gradlew --quiet ktlintFormat detekt` (pre-commit); covers module sources, the root/settings/module build scripts and `build-logic` |
| On push | `./gradlew check`: unit and Robolectric tests, Android lint, ktlint, detekt, and the **JaCoCo 90% line-coverage floor on every core module** |

## UI layer

All UI is Compose in `:app` and is wrapped in `PftTheme` (`ui/theme`): light/dark resolution,
opt-in dynamic colour or the default Graphite scheme, and fixed money colours, provided through Compose CompositionLocals (no
new interfaces). Shared components live in `ui/common`. The design system (tokens, one-hand
layout, motion, icons) is specified in `docs/plans/2026-10-29-m1a-design-system.md`; what is built
is documented in `docs/architecture/design-system.md`. Slice DS1 delivered the colour tokens,
`PftTheme`, the day/night window themes and edge-to-edge; DS2 the type, shape and spacing tokens, the
bundled Newsreader serif, the Roborazzi screenshot harness and the debug design catalogue.

## Security posture of the shell

The manifest requests no permissions, disables backup, exports only the launcher activity and sets
`FLAG_SECURE`; `ManifestHardeningTest` pins this (details in `app/README.md`).
