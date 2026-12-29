# Plan: M1a slice H — App lock, diagnostics, release (reviewed and consolidated)

| Field       | Value |
|-------------|-------|
| Date        | 2026-12-26 |
| Author      | architect |
| Status      | Owner answered §12 on 2026-12-26 and added quick add (HD17); Q10 confirmed the same day |
| Related ACs | PRD SEC-2 (app lock, biometric or device credential, configurable auto-lock, hidden in recents), SEC-5 (no content in logs or diagnostics), §9 "Observability without leakage" and "Responsiveness", roadmap R-3 (launch-failure screen), REL-1 / roadmap R-6 (release gate), TECHNICAL.md §3 (release signing from env, fail closed), M1a exit criterion (a real month on the phone); CLAUDE.md §3.7, §3.8, Rule C |
| Plan owner  | akashg (repo owner) |

**Foundation.** Slice G is merged to `main` (PR #173, `a8225acb`); the schema is v11 (`app/src/main/kotlin/dev/imagh/pft/app/data/PftDatabase.kt:101`). Slice H needs **no schema change** (§4). Cut `feat/m1a-hardening` from that `main`. Every `file:line` below was taken at `a8225acb`; paths under `app/` are relative to `app/src/main/kotlin/dev/imagh/pft/app/` unless they start with `app/`.

**Why this plan exists.** Slice H is specified only in outline: the M1a plan's H1/H2/H3 (`docs/plans/2026-10-28-m1a-core-ledger.md:458-476`), its PR row (`:503`), its docs rows (`:572`, `:581`, `:583`), its acceptance list (`:609-616`), the design-system rows "the lock screen uses `PftTheme`, and the timeout row joins AP1's `SettingsScreen`" (design plan `:813`) and the forward notes left by slices E and A5 (catch-up behind unlock; the launch-failure screen, roadmap R-3). This plan checks them against the code after slices A to G and is the **one** document an agent is briefed from, by section. Where they conflict, this plan wins; §2.2 lists every change. Decisions are **HD1..HD16** (never confused with step ids H1a..H3d).

---

## 1. Requirement

**Need.** Everything the owner needs for a real month is built, but three things stop the app going onto a phone. Anyone holding the unlocked phone can open it and read every balance. When something goes wrong there is nothing to look at: a failed start crash-loops with no explanation, and there is no screen showing whether the database is healthy. And there is no signed release build, no proof that the minified build works, and no measurement of the app at a realistic size. Slice H closes these three gaps. It is the last M1a slice before acceptance.

**Done means:**
1. **App lock (SEC-2).** The app is locked at every cold start and after it has been in the background for at least the chosen time (default 1 minute). It unlocks with a strong biometric or the device PIN, pattern or password. While it is locked, no screen content is composed. A phone with no screen lock cannot open the app (fail closed), and the lock screen says why. Unlocking returns you to where you were. Recurring catch-up runs only while the app is unlocked.
2. **Settings.** More → Settings has "Lock after" (Immediately, 30 seconds, 1 minute, 5 minutes, 15 minutes). A change is audited. Settings also holds Diagnostics and the app version.
3. **Launch failure (roadmap R-3).** A failed pre-migration backup, a database that cannot be opened, or any other unexpected exception at start shows the fail-closed screen with a fixed code, never exception text, and never opens a second database over a failed attempt.
4. **Diagnostics (§9, SEC-5).** One screen shows only numbers and fixed codes: app and schema versions, encryption and SQLite versions read from the database, row counts, the breakdown mismatch count, the last catch-up run this session, safety-copy count and the database file size. A test proves no amount, name or payee appears in it.
5. **Release.** `./gradlew :app:assembleRelease -Ppft.signRelease=true` produces an APK signed with the owner's key from the environment. It fails with a clear message (variable names only) if any value is missing. A scripted smoke test proves that the minified build launches, that SQLCipher opens under R8, that `FLAG_SECURE` holds, and that the signing certificate is the recorded one. The app has been measured at 50,000 transactions and the numbers recorded.
6. **Gates.** `./gradlew check` is green, with coverage ≥ 90% on the `core` modules (core is untouched, so this is a regression check). The manifest requests only `USE_BIOMETRIC`. Nothing logs content.

**Quick add (owner, 2026-12-26):** "keep applock but there should a shortcut to add transactions without unlocking". A transaction can be added without unlocking the app, from a launcher shortcut or the lock screen (HD17, step H1d). This is a deliberate exception to SEC-2, recorded in the PRD by H0.

7. **M1a acceptance (H-final).** The M1a plan §11 walk-through passes on `pft35` with a release build. The first install on a phone then waits for the REL-1 review (roadmap R-6; §12 Q9).

**Out of scope.**
- **Other roadmap items:** encrypted backup and restore (D-3), export (D-2), the Cashew import (slice I), and the appearance settings (AP1, which later adds its section to the Settings screen built here).
- **Improvement phases:** persistent counters, a crash record and a diagnostics export (P-1), a written threat model (P-2), and any optimisation, which is P-3 if the H3d measurement misses (PRD §6.3).
- **Not built in H:** a "lock now" action, an idle timeout while the app is in the foreground, turning the lock off (§12 Q2), a retry button on the launch-failure screen, and narrowing the SQLCipher keep rule (HD13).
- **The toolchain bump** (the Kotlin CVE suppression ends 2027-01-31). It is a separate plan; §10 flags it.

## 2. Current state

### 2.1 What H plugs into (reuse as is)

**Startup and lifecycle**
- `MainActivity` is a `ComponentActivity` (`MainActivity.kt:26`). It sets `FLAG_SECURE` before anything else (`:28`) and draws `PftRoot(container)` (`:36`). `PftApplication.container` is `open` for test substitution (`PftApplication.kt:17-19`).
- `AppContainer(openDatabase, baseClock, io, attachCatchUp)` (`di/AppContainer.kt:50-55`) opens the database once on a process scope. It builds the one `ForegroundCatchUp` and hands it to `attachCatchUp` (`:61-73`). A failure is cached and rethrown, never retried (`:34-36`). `attachToProcessLifecycle` posts `addObserver` to the main looper (`:102-104`).
- `ForegroundCatchUp : DefaultLifecycleObserver` runs on every `ON_START`. It is single-flight through `Mutex.tryLock` (`recurring/ForegroundCatchUp.kt:48-77`), and `runs` ticks after a run that wrote something (`:62`). It logs `RecurringCatchUpRan` with counts and a duration (`:86`, `:99-100`).
- `AppStart.Ready(services, catchUpRuns)` / `KeyUnavailable(reason)` (`di/AppStart.kt:12-27`).
- `LaunchViewModel` maps `container.open()` and `identity.currentIdentity()` to `LaunchState` (`ui/LaunchViewModel.kt:68-88`). Anything other than `IdentityCorrupt` is not caught (`:52-54`), which is roadmap R-3.
- `PftRoot` draws nothing while `Opening`, `DataUnavailableScreen` on the two fail-closed states, and `PftNavHost` when `Ready` (`ui/PftRoot.kt:35-43`).
- `DataUnavailableCause` is sealed, and its codes can only be enum names or constants (`ui/startup/DataUnavailableCause.kt:13-34`). `DataUnavailableScreen(cause)` (`ui/startup/DataUnavailableScreen.kt:34-60`) has no reset action.
- `PreMigrationBackupFailed` carries a fixed message (`data/PreMigrationBackup.kt:18-20`), and `DbKeyUnavailable.Reason` is an enum (`security/DbKeyUnavailable.kt:21`).

**Settings**
- `SettingsService.get/set` is audited, with keys matching `[a-z][a-z0-9_]*`; a no-op write writes nothing; `set` needs an identity (`core/ledger/src/main/kotlin/dev/imagh/pft/ledger/settings/SettingsService.kt:22-62`). `AppSetting`'s KDoc already names `auto_lock_seconds` as its example (`AppSettingsRepository.kt:16-19`).
- `BudgetSettingKeys` is the pattern for an untrusted stored value: parse strictly, never throw, and write only what parses back (`core/budget/src/main/kotlin/dev/imagh/pft/budget/BudgetSettingKeys.kt:17-61`).

**Platform security precedent.** `KekSource` is an internal interface over the Keystore with a JVM fake (`security/KekSource.kt:18`). That is the shape HD3 copies for the authenticator.

**Data reads for diagnostics**
- `PftDatabase` declares 22 entities (`data/PftDatabase.kt:67-89`) and `VERSION = 11` (`:101`).
- `TransactionLineDao.breakdownMismatchCount()` exists (`data/transaction/TransactionLineDao.kt:60-66`). Until now it was used only by tests; its M1a role is "shown in H2 as a number" (itemised plan `:136`).

**UI blocks.** `CollapsingHeaderScaffold`, `GroupedSection` (whose catalogue row already names "AP1/H1 settings, H2 diagnostics", `docs/architecture/code-structure.md:204`), `ListItem` rows with `GroupedSectionDefaults.listItemColors()` (as `MoreRow`, `ui/more/MoreScreen.kt:131-149`), `PftBottomSheet`, `SelectField`, `EmptyState` and `PftSymbol.LOCK` (`ui/theme/PftSymbol.kt:44`). More's rows are nullable callbacks (`ui/more/MoreScreen.kt:53-61`).

**Logging.** `SafeLog.event(LogEvent)` (`log/SafeLog.kt`). `LogEvent` fields are numbers, enums or durations only (`log/LogEvent.kt:8-12`), and every new event gets a sample in `LogEventShapeTest`.

**Build and release**
- `buildTypes.release` has R8 on and deliberately no `signingConfig` (`app/build.gradle.kts:36-45`).
- `verifyReleaseShrink` depends on `assembleRelease` (`:151`), and `check` depends on it (`:259`).
- The SQLCipher blanket keep rule is at `app/proguard-rules.pro:26`.
- sqlcipher-android is 4.7.2 (`gradle/libs.versions.toml:11`), bundling SQLite 3.49.1 (`app/README.md:731-733`).
- Two dependency-check suppressions expire on **2026-12-31** (`config/dependency-check/suppressions.xml:21`, `:41`), and the first says "Expires so it comes back for review before the H3 release work" (`:36`).
- The release smoke recipe (sign a copy with a throwaway key, `am start`, `pidof`, logcat grep) is in the digest (`docs/learnings/digest/build.md:35`).
- The locale filter (`resourceConfigurations`) is a pending owner decision (`build.md:34`).

**Manifest.** No permissions at all (`app/src/main/AndroidManifest.xml:5-17`); `ManifestHardeningTest` asserts "merged manifest requests no permissions" (`app/src/test/kotlin/dev/imagh/pft/app/ManifestHardeningTest.kt:113`) and `FLAG_SECURE` (`:165`).

**Debug source set.** `devRoutes()` / `DevHeaderActions` have release twins that add nothing (`app/src/debug/kotlin/dev/imagh/pft/app/DevEntry.kt:20-31`, `app/src/release/.../DevEntry.kt:12-21`).

### 2.2 Review findings: what changes against the earlier plans

| # | Earlier text | Finding against the code | This plan |
|---|---|---|---|
| 1 | Design plan `:813`: "the timeout row joins AP1's `SettingsScreen`" | AP1 is not built; `docs/features/appearance.md` says its screen "arrives in AP1" | H1c builds the Settings screen; AP1 later adds its Appearance section (HD7) |
| 2 | M1a H1: `BiometricAuthenticator` on BiometricPrompt | `androidx.biometric` needs a `FragmentActivity` (`MainActivity` is a `ComponentActivity`, `:26`) and two new dependencies | the **platform** `android.hardware.biometrics.BiometricPrompt` (API 30+, minSdk 33), no new dependency (HD3) |
| 3 | M1a H1: `AppLockPolicy` plus `LockGate` plus authenticator | a separate policy class would have one caller | one `AppLock` (state and rules, a lifecycle observer like `ForegroundCatchUp`), `LockGate` and `DeviceAuthenticator` (HD2, HD3) |
| 4 | M1a H1 / slice E note: "catch-up runs only after unlock" | `ForegroundCatchUp` is itself the process observer (`:48`, `:68`) and is attached at open (`AppContainer.kt:66-67`) | `AppLock` becomes the observer and starts catch-up when the app is foreground **and** unlocked (HD5) |
| 5 | M1a H2: "last catch-up time" | nothing stores it | the last run since the process started, held in memory; persistent counters are P-1 (HD10) |
| 6 | M1a H2: "DB encryption = on" | a constant would prove nothing | read the database file's first 16 bytes; SQLite's plain header shows "Not encrypted" (HD10, amended 2026-12-28) |
| 7 | M1a H3 Red: "`assembleRelease` without the signing env fails" | `check` builds `assembleRelease` through `verifyReleaseShrink` (`:151`, `:259`), so that would break every check run without the key | signing on request (`-Ppft.signRelease=true`), failing closed; a plain `assembleRelease` stays unsigned, so it cannot be installed (HD11) |
| 8 | M1a H3: `ReleaseSmokeTest`, instrumented on the release build | instrumenting a minified build needs `testBuildType = "release"` for every instrumented test, plus test keep rules | a scripted smoke (`tools/release/smoke.py`) with unit-tested parsers, run on `pft35` (HD12) |
| 9 | M1a H3: narrow `-keep class net.zetetic.database.** { *; }` | a JNI break shows only at runtime, the gain is a few KB, and nothing measured a need | keep the rule and measure what it costs; narrowing is P-3 if wanted (HD13, §12 Q8) |
| 10 | M1a Q8: the SQLCipher bump is "pending owner approval" | two suppressions lapse on 2026-12-31, after which the PR security scans fail | a pins-only PR (H-pins) straight to `main`, first, once the owner approves (HD14, §12 Q1) |
| 11 | Root `README.md:5`: "next are slices H (app lock and backup)" | H has no backup; D-3 is not M1a | fix the wording in H0 |
| 12 | `app/README.md:721-722`: "today nothing reads or writes a setting" | `home_budget_ids` has been read and written since D4 | fix in H1c (the first PR to add a setting) |
| 13 | M1a §11 step 3: `run-as ... head -c 16 databases/pft.db` | `run-as` works only on a debuggable build | run that check on the debug build; the release smoke covers the release build |

## 3. Design & decision

**HD1 — Where things live.** No new module, and `core` is untouched (the lock is app-shell behaviour, not ledger logic). New packages:
- `app/security/`: `AppLock`, `LockState`, `AutoLockTimeout`, `DeviceAuthenticator`, `PlatformDeviceAuthenticator`.
- `app/ui/lock/`: `LockGate`, `LockScreen`, `LockTexts`.
- `app/ui/settings/`: `SettingsScreen`, `SettingsViewModel`, `SettingsUiState`.
- `app/ui/diagnostics/`: `DiagnosticsScreen`, `DiagnosticsViewModel`, `DiagnosticsUiState`, `DiagnosticsReads`.
- `app/data/diagnostics/`: `DiagnosticsDao`, `DiagnosticsCounts`.
- `app/ui/startup/`: `StartFailure` and `DataUnavailableCause.StartFailed`.
- Debug only (`app/src/debug/`): `dev/LargeLedgerSeeder`.

Direction is unchanged: `app → core`.

**HD2 — The lock model: a UI gate, not crypto.** The database key's KEK stays **not** user-authentication-bound (`docs/architecture/persistence-and-security.md:63-68`; M1b's receiver writes while locked). At-rest protection is SQLCipher plus the Keystore, as now; the lock stops a person holding the unlocked phone. `AppLock` is process-scoped (built by `AppContainer`, so an activity recreation never relocks) and is a `DefaultLifecycleObserver` on `ProcessLifecycleOwner`. `state: StateFlow<LockState>` is one of `Locked`, `Authenticating`, `Unlocked` or `Unavailable`. The rules:
- A new process starts `Locked`.
- At `ON_STOP` while `Unlocked`, it records `stoppedAt = elapsedRealtime()`.
- At `ON_START`, `Unlocked` with `elapsed ≥ timeout` becomes `Locked`. Otherwise it stays `Unlocked` and calls `onForegroundUnlocked` (HD5).
- **While `Authenticating`, `ON_STOP` and `ON_START` are ignored.** The device-credential screen is another activity and stops ours; with "Immediately" it would otherwise relock in a loop.
- `authSucceeded()` sets `Unlocked`, then `onForegroundUnlocked`. `authEnded(code)` (cancelled, lockout, error) sets `Locked` and keeps `code` for a fixed message. There is no automatic retry loop.
- **Time is `SystemClock.elapsedRealtime()`**, monotonic and counting deep sleep, injected as `() -> Long`. Wall-clock time is never used, so changing the phone's date or time cannot skip the lock.
- **Availability** is checked at every `ON_START` and before a prompt. With no secure lock screen the state is `Unavailable` and stays locked (fail closed). The lock screen says "Set a screen lock on this phone to open the app" and offers to open the phone's security settings (`Settings.ACTION_SECURITY_SETTINGS`, an implicit system intent with no data).
- "Immediately" is a timeout of 0. `ProcessLifecycleOwner` reports `ON_STOP` about 700 ms after the last activity stops, so a switch back within that window is not a background trip (written in the feature doc).

*As built (H1a), in addition to the rules above:*
1. A success that arrives while the app is stopped is trusted only until the next start, and that start must come within max("Lock after", 30 s). The 30 s is a constant, not a setting.
2. `onForegroundUnlocked` never runs while the app is stopped: after a success while stopped it runs at the next start.
3. `authEnded(SUCCESS)` records `FAILED`; only `authSucceeded` unlocks.

**HD3 — `DeviceAuthenticator`: the platform prompt behind a small interface.**
- `interface DeviceAuthenticator { fun availability(context): Availability; fun authenticate(activity, onResult: (AuthResult) -> Unit) }`.
- `PlatformDeviceAuthenticator` uses `android.hardware.biometrics.BiometricPrompt.Builder(...).setAllowedAuthenticators(BIOMETRIC_STRONG or DEVICE_CREDENTIAL)`. With a device credential allowed there is no negative button. Availability comes from `BiometricManager.canAuthenticate(same flags)`. Errors map to a fixed `AuthResult` enum (`SUCCESS`, `CANCELLED`, `LOCKED_OUT`, `UNAVAILABLE`, `FAILED`); the platform's `errString` is never shown or logged.
- Permission: `USE_BIOMETRIC` (a normal, install-time permission).
- **Abstraction check:** the platform service is an external boundary that JVM tests cannot reach, the same reason `KekSource` is an interface. It has two implementations: the platform one, and `FakeDeviceAuthenticator` in `app/src/test`. No factory.
- `PftApplication` gains `open val authenticator: DeviceAuthenticator` (lazy, platform), so Robolectric activity tests substitute the fake, as they substitute `container`.

*As built (H1a):* the caller reports each prompt exactly once: `authEnded(FAILED)` if `authenticate` throws, and the `CancellationSignal` is cancelled when the activity is destroyed.

**HD4 — The gate.** `PftRoot`'s `Ready` branch becomes `LockGate(lock, authenticator) { PftNavHost(...) }`.
- **While the state is not `Unlocked`, the content is not composed**, so no semantics tree is exposed to accessibility services.
- The navigation host sits inside a `SaveableStateHolder.SaveableStateProvider(key)`, so on unlock the back stack and saved text come back. ViewModels live in the activity's store through the nav entries, so they survive too (§12 Q4).
- The fail-closed and launch-failure screens are **not** gated: they hold no data.
- The database open runs while the lock screen shows; only the UI waits.
- The lock screen prompts automatically once each time it becomes locked, on the first `RESUMED`. After that it shows an "Unlock" button, and the fixed message for the last `AuthResult`.
- It uses `PftTheme` and `PftSymbol.LOCK`, and has no amount, name or app data on it.

**HD5 — Catch-up after unlock.** `ForegroundCatchUp` stops being a lifecycle observer: `onStart(owner)` becomes `start()` with the same single-flight body.
- `AppLock(onForegroundUnlocked = catchUp::start)`. The container's seam `attachCatchUp: (ForegroundCatchUp) -> Unit` becomes `attachLock: (AppLock) -> Unit`, with the default `attachToProcessLifecycle` registering the lock. `ContainerCatchUpScanTest` is renamed and kept, so every test container still passes its own no-op.
- The app keeps exactly one background writer, which runs only while the app is in the foreground and unlocked.

**HD6 — The timeout setting.** Key `auto_lock_seconds`, through `SettingsService`, so every change is audited.
- `AutoLockTimeout` is an enum: `IMMEDIATELY(0)`, `S30(30)`, `M1(60)`, `M5(300)`, `M15(900)`. `parse(stored: String?)`: null gives `M1` (the default); a stored value that is not one of the five gives **`IMMEDIATELY`** (fail closed: a tampered or garbled value can only make the lock stricter). It never throws.
- `format(option)` writes the seconds.
- `AppLock` loads the value once, when the container opens, on IO. `setTimeout(option)` is called by the Settings ViewModel after `SettingsService.set` succeeds, so the lock never runs on a value that was not saved.
- Before setup, `get` returns null, which gives the default.
- Configuration rule (CLAUDE.md §3.5): runtime and per-user, so it belongs in the DB. The option list itself is a static code constant.

**HD7 — The Settings screen.** More gains a "Settings" row (supporting text "App lock and diagnostics"), drawn last. The route `settings` is a direct child of `MAIN`, as the loan and goal routes are (top-level functions in `ui/nav/SettingsRoutes.kt`).
- The screen is a `CollapsingHeaderScaffold` with two `GroupedSection`s:
  - **Security**: "Lock after", showing the value; tapping it opens a `PftBottomSheet` with the five choices.
  - **About**: "Diagnostics" (opens the diagnostics screen) and "Version 0.1.0 (1)".
- AP1 adds an Appearance section above Security later.
- Every row is at least 48dp; the choice sheet reads the selected option.

**HD8 — The launch-failure screen (roadmap R-3).**
- `LaunchViewModel` catches `Exception` from `container.open()` and from `currentIdentity()`. An `Error` propagates, as in `ForegroundCatchUp`. A `CancellationException` is rethrown only when the caller's own coroutine was cancelled (`ensureActive()`); one thrown by the open or the identity read while the caller is still active is `START_FAILED`, or the app would stay on `Opening` with nothing logged (owner approved, 2026-12-28; the plan first said it is always rethrown).
- `StartFailure.of(e)` is a pure classifier into the enum `BACKUP_FAILED` (`PreMigrationBackupFailed`), `DATABASE_UNOPENABLE` (the SQLite exception type SQLCipher throws for a damaged or wrongly keyed file, confirmed by the H2a developer against `EncryptedDatabaseTest`'s damaged-header case) and `START_FAILED` (anything else).
- The new state is `LaunchState.StartFailed(code)`. `PftRoot` draws `DataUnavailableScreen(DataUnavailableCause.StartFailed(code))`, with one explanation string per code and `Code: <enum name>`.
- It logs `LogEvent.StartFailed(code)` once.
- **There is no retry.** The container caches the failure (`AppContainer.kt:34-36`), so a second open is impossible within the process. The explanation tells the user to restart the phone if reopening the app does not help.

**HD9 — Diagnostics: what it shows.** Every value is a number, a version or a fixed code. There are no names, amounts, ids, paths, dates of transactions or exception text.
- **App:** version name and code (`PackageManager`), and the build type ("release" or "debug").
- **Database:**
  - Schema version: `PftDatabase.VERSION` and the open database's version, which must agree.
  - Encryption: from the database file's header (HD10, amended 2026-12-28), with SQLCipher's version (`PRAGMA cipher_version`) beside it.
  - SQLite version: `sqlite_version()`, so the CVE question is visible on the phone.
  - File size in MB.
  - Safety copies: how many pre-migration copies exist, and the newest one's schema version.
- **Records:** live row counts for accounts, categories, tags, transactions, transaction lines, budgets, recurring rules, recurring dates, loans, goals, audit entries, users and devices; tombstoned rows are counted apart for transactions only.
- **Integrity:** the breakdown mismatch count, which should be 0 and is drawn in the warning tone when it is not.
- **Background:** the last recurring check since the app started: its time (wall clock, minute precision), counts of added, waiting, blocked and failed, and how long it took. If no check has run yet, it says "Not run since the app started".
- **Lock:** the "Lock after" value, and whether a device credential is available.
- There is no export or share (P-1, decision 17). The screen reads once on open and on Refresh.

**HD10 — Diagnostics: how it reads.** `DiagnosticsDao.counts(): DiagnosticsCounts` is **one** `@Query` returning one row of scalar sub-selects (`SELECT (SELECT COUNT(*) FROM account WHERE deleted_at IS NULL) AS accounts, ...`), with constant SQL and no arguments.
- The versions: `sqlite_version()` through `@Query`. `PRAGMA cipher_version` through Room's `@Query` if Room accepts it; otherwise a **constant** string on `openHelper.readableDatabase.query(...)` (no input, so no injection surface; `@RawQuery` stays banned). The step records which one was used.
- **Amendment, 2026-12-28 (owner).** `PRAGMA cipher_version` names the SQLCipher library, not whether the file is encrypted: SQLCipher answers it on a plaintext file too. "Encrypted" is decided from the file's first 16 bytes: `SQLite format 3\0` means not encrypted, any other 16 bytes mean encrypted, and a missing, short or unreadable file is unknown and never shown as encrypted. `cipher_version` is kept as a version string only. This replaces the Step H2b Red line that derives "Not encrypted" from a null cipher version. H2b used the constant query on `openHelper.readableDatabase` (Room's `@Query` takes no `PRAGMA`).
- The mismatch count reuses `TransactionLineDao.breakdownMismatchCount()`.
- `ForegroundCatchUp` gains `lastRun: StateFlow<CatchUpRun?>` (time, the four counts and the duration, set after each run, including a failed one with `failed = true`). It reaches the screen through `AppStart.Ready` → `LaunchState.Ready` → `PftNavHost`, as `catchUpRuns` does.
- `DiagnosticsReads(services, database, context, lock, lastRun)` assembles `DiagnosticsUiState` in one `runner.inTransaction` for the database parts. Nothing is written.

**HD11 — Release signing on request, failing closed.**
- `app/build.gradle.kts` defines `signingConfigs.release` and sets it on the release build type **only when** the Gradle property `pft.signRelease=true` is given.
- It then reads `ANDROID_KEYSTORE_PATH`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS` and `ANDROID_KEY_PASSWORD` (environment first, then a Gradle property of the same name, so `~/.gradle/gradle.properties` works; TECHNICAL.md `:56`).
- If any is missing, or the keystore file does not exist, configuration fails with "Release signing needs ANDROID_KEYSTORE_PATH, ... ; missing: <names>". It names variables only, never values or the path.
- Without the property, `assembleRelease` stays unsigned. `check` and `verifyReleaseShrink` are unchanged, and an unsigned APK cannot be installed, so no installable release exists without the key.
- **Rejected:** signing every `assembleRelease`, which would break `check` without the key and pull the key into every pre-push run; and a separate `signedRelease` build type, which doubles the R8 work.
- **Certificate pin.** After the owner signs the first release, its certificate SHA-256 is committed in `config/release/signing-cert-sha256.txt`. It is public, not a secret. The smoke script (HD12) refuses an APK signed with any other certificate, which enforces the "signing key is permanent" rule (M1a Q4).
- **Version rule:** every phone release increases `versionCode` by one (a sideload update with a lower code fails). This is documented in `docs/guides/release.md`, and nothing is automated.
- The keystore is made by the owner with `keytool`, kept outside the repo and **backed up offline**: losing it means no update can be installed. Agents never read, create or move it (Rule C protected paths).

**HD12 — The release smoke is scripted.** `tools/release/smoke.py` uses the Python standard library only and is run as `python3 -I tools/release/smoke.py --apk <path> --serial emulator-5554`. It:
1. checks the APK's certificate with `apksigner verify --print-certs` against the pin, when the pin exists;
2. runs `adb install -r` and `am start -n dev.imagh.pft/dev.imagh.pft.app.MainActivity`;
3. waits 6 s and checks that `pidof` is alive;
4. reads logcat for that pid: it fails on `FATAL EXCEPTION`, `ClassNotFoundException`, `NoSuchMethodError`, `NoSuchFieldError` or `UnsatisfiedLinkError`, and requires one `pft: db_opened` line (SQLCipher's JNI works under R8);
5. checks that `dumpsys window` shows `FLAG_SECURE` on the app's window (the only proof that it survives R8; the JVM tests run unminified).

Its parsing functions have unit tests (`tools/release/test_smoke.py`), run by a new pre-commit hook `tests-release-tools`, as the other tool folders are. Device commands run only when it is invoked by hand. It replaces the M1a plan's instrumented `ReleaseSmokeTest` (§2.2 row 8).

**HD13 — R8 and APK size.**
- Keep the blanket SQLCipher rule (`proguard-rules.pro:26`): a wrong narrowing fails only at runtime, inside JNI. The rule's cost is measured (build once without it, compare `classes.dex`, discard), and the comment is updated with the number (§12 Q8).
- ABI filter: `buildTypes.release.ndk.abiFilters += "arm64-v8a"` if the owner confirms both phones (§12 Q7). Debug keeps every ABI, so `pft35` and the instrumented tests are unaffected.
- The locale filter (`resourceConfigurations += "en"`, about 141 KB, `build.md:34`) is part of the same question.
- Each change is measured per entry (`unzip -lv`) before and after, and recorded.

**HD14 — The SQLCipher bump (H-pins, §12 Q1).** Move sqlcipher-android to 4.10.0, or to the newest 4.x then published, provided its bundled SQLite is ≥ 3.50.2, read from the `.so`, not from release notes (`data-and-core.md:16`).
- Rerun `EncryptedDatabaseTest`, `EncryptedMigrationTest` and `EncryptedFtsTest` on `pft35`, then the smoke recipe on a minified build.
- Refresh the lock and verification metadata, additions only (`build.md:14`, `:17`).
- Re-review the two suppressions that lapse on 2026-12-31. The `androidx.sqlite` false positive gets a new reason and a new expiry that names the bundled SQLite version. The `kotlin-stdlib-jdk7/8` 1.8.20 one is renewed with a new date, or dropped if resolution no longer selects 1.8.20.
- This is a **pins-only PR to `main`** (CLAUDE.md §6: unrelated changes get their own PR). It is crypto, so the owner is asked first (CLAUDE.md §8).

**HD15 — The 50k measurement (H3d).**
- `LargeLedgerSeeder` (debug source set only) builds deterministic synthetic data: account, category and payee words from a fixed list (no real names), amounts from a seeded `Random`, and dates spread over 24 months. It writes **through the real services**: `TransactionService`, `TransferService` for about 5% of rows, and items on about 10%. That covers the audit, FTS and line paths. It writes in batches of 500, one `runner.inTransaction` per batch.
- It is reached from a debug-only "Seed 50,000 transactions" action on the design catalogue route. `devRoutes(services)` gains the services in both twins; the release twin still adds nothing.
- **Measuring:**
  1. Seed on a debug build.
  2. `adb install -r` a release APK signed with the debug key over it (same signature, so the data is kept; recipe in the design plan `:962`).
  3. Measure on that minified build:
     - cold start to the lock screen (`am start -W`);
     - unlock to the first Home frame;
     - opening the Transactions tab, a search, a month scroll (`dumpsys gfxinfo dev.imagh.pft framestats`, janky-frame share) and opening the add form.
- Five runs each, median recorded in learnings and in a PRD §9 note.
- **No optimisation in H:** a miss is recorded, and P-3 is planned from it.

**HD16 — Errors, logs and abstraction.**
- **New `LogEvent`:** only `StartFailed(code)` (H2a). Lock events are not logged (no need, and a lock count says when the phone was used).
- **New interfaces:** only `DeviceAuthenticator` (HD3). Everything else is concrete: `AppLock`, `AutoLockTimeout`, `StartFailure`, `DiagnosticsReads`, `DiagnosticsDao` (a Room DAO), the screens and the seeder.
- **Rejected:** a generic "settings row" framework (AP1 can extract one when it adds the second section's rows), a policy class separate from `AppLock`, `androidx.biometric`, Macrobenchmark (a new dependency; P-3 if needed), and stored diagnostics counters (P-1, a schema change).

**HD17 — Quick add without unlocking.**
- **Entry points:** a static launcher shortcut "Add transaction" (long-press the app icon; it can be dragged to the home screen) and an "Add transaction" button on the lock screen.
- **A separate, non-exported `QuickAddActivity`** that hosts only the existing transaction form (create mode). It never composes `PftNavHost`, so nothing leads from it into the app. It sets `FLAG_SECURE`. The H1d developer confirms on `pft35` that the shortcut starts a non-exported activity; if it cannot, ask before exporting anything.
- **What it shows:** the form as it is, so account, category, tag and budget **names**. No balances, past entries or payee suggestions.
- **After Save:** a "Saved" message, then the activity closes. The entry cannot be viewed or edited without unlocking. It is written through `TransactionService` / `TransferService`, so it is audited and attributed as usual.
- **It never extends an unlock:** opening quick add calls `AppLock.lock()`, so it can only make the app more locked. Recurring catch-up does not run from it.
- **Fail closed:** before first-run setup, with no screen lock (`Unavailable`), or on a failed start, it shows no form.
- **The phone itself must be unlocked:** the activity does not set `showWhenLocked`.

## 4. Data model & schema

**No schema change.** The database stays at v11.
- The auto-lock timeout is an `app_setting` row (`auto_lock_seconds`, the value in seconds as text), written only through `SettingsService` and so audited as `app_setting` CREATE/UPDATE.
- The last catch-up run is held in memory only.
- `DiagnosticsDao` is read-only; adding a DAO with no entity does not change the schema JSON (H2b checks that `app/schemas/.../11.json` is byte-identical).
- The next free version is still v12.

## 5. Flows

**Cold start.**
1. `MainActivity` sets `FLAG_SECURE`, then `PftRoot`, then `LaunchViewModel`, then `container.open()` on IO.
2. The container builds `AppServices`, reads `auto_lock_seconds`, builds `ForegroundCatchUp` and `AppLock(Locked, onForegroundUnlocked = catchUp::start)`, `attachLock(lock)`, and returns `AppStart.Ready(services, runs, lastRun, lock)`.
3. `PftRoot` draws `LockGate`: the lock screen. On `RESUMED` it calls `lock.beginAuth()`, then `authenticator.authenticate(activity)`.
4. On success: `lock.authSucceeded()` sets `Unlocked`, the gate composes `PftNavHost`, and `catchUp.start()` runs.

**Back from the background.** `ON_STOP` records the time. `ON_START`: if `elapsed ≥ timeout`, the state becomes `Locked` and the gate drops the content (its saveable state is kept); otherwise `catchUp.start()`. After an unlock, the same screen comes back.

**Change "Lock after".** Settings → `SettingsViewModel.choose(M5)` → `SettingsService.set("auto_lock_seconds", "300")` (audited) → `lock.setTimeout(M5)`.

**Failed start.** `container.open()` throws `PreMigrationBackupFailed`. `LaunchViewModel` maps it with `StartFailure.of`, giving `StartFailed(BACKUP_FAILED)`, and logs `start_failed code=BACKUP_FAILED`. `PftRoot` draws `DataUnavailableScreen`. Nothing is retried.

**Diagnostics.** More → Settings → Diagnostics → `DiagnosticsViewModel` → `DiagnosticsReads.read()` (one transaction: counts, versions, mismatch count; plus file facts, `lastRun.value` and the lock's state) → `DiagnosticsUiState` (numbers and codes only) → the screen.

**Signed release.** With the owner's four env values set: `./gradlew :app:assembleRelease -Ppft.signRelease=true`, then `python3 -I tools/release/smoke.py --apk app/build/outputs/apk/release/app-release.apk`, then the REL-1 review, then sideload.

## 6. Implementation steps (TDD-ordered)

**Conventions** (as slice G §6):
- App JVM tests are Robolectric, under `app/src/test/kotlin/dev/imagh/pft/app/`, with `HostedComposeRule`, `awaitMain`, real in-memory Room through `RoomTestKit`, `PftDatabase.closeWhenIdle()` and a fixed clock (zone `Asia/Kolkata`).
- `AppLock` tests are plain JVM. They call `onStart` and `onStop` with a stub `LifecycleOwner`, as `ForegroundCatchUpTest` does (`:77`), plus a fake ticker and a fake authenticator.
- `FakeDeviceAuthenticator` lives in `app/src/test/.../testing/`. Its availability and its result are scripted per test, and it can be held mid-authentication.

**Every step:**
- **Start.** Read `docs/learnings/DIGEST.md` and the parts the phase touches:
  - every code PR: `process.md` and `testing.md`;
  - lifecycle, container and Room: `data-and-core.md`;
  - Gradle, manifest, R8 and dependencies: `build.md`;
  - screens: `compose-ui.md` and `forms-and-lists.md`.

  Run `graphify query` before reading source. Check the step against the base branch, and record any drift here first.
- **Tests.** Run every Gradle test through `python3 -I tools/agent/runner.py start <worktree> <tag> <gradle args>` (Bash timeout 600000), then `runner.py wait <tag>`. Never run `./gradlew` test tasks directly, and never use a `sleep` wait.
- **Proof.** See red first. Mutation-check each guard with `runner.py mutate` against its one test class; the lock rules and the no-content assertions are the guards that matter most.
- **Wrap-up.** Add new `*Samples.kt` prefixes to `mustBeRemoved` (`app/build.gradle.kts`). Write a learnings entry. Run `graphify update .` when the structure changed.

### Step H0 — Record this plan (docs only)
- **Edits:**
  - this file, with the owner's §12 answers;
  - a pointer block under M1a §6 "Slice H" (`:458`) naming §6 here as the replacement for H1/H2/H3;
  - the M1a PR row (`:503`);
  - the PRD: roadmap R-3's status, "planned in slice H2a" (`docs/PRD.md:97`), and the SEC-2 quick-add exception (`:272`, decision 40);
  - root `README.md:5`: "next are slices H (app lock, diagnostics and the release build) and I";
  - a learnings entry for §2.2.
- **Tier:** T0.

### Step H-pins — SQLCipher bump and suppression review (pins only, to `main`). Uses HD14; §12 Q1
- **Red:** none new; this is a dependency change under the existing tests. Before bumping, run `EncryptedDatabaseTest`, `EncryptedMigrationTest` and `EncryptedFtsTest` on `pft35`. After the bump they are the guard, plus `check` and `dependencyCheckAggregate`. Record the bundled SQLite version from the new `.so` (`strings libsqlcipher.so | grep -m1 '^3\.'` or `sqlite_version()` in `EncryptedDatabaseTest`).
- **Green:**
  - `gradle/libs.versions.toml:11`;
  - the lockfiles and `verification-metadata.xml` (additions only, plus removal of entries nothing resolves);
  - the two suppressions re-reviewed (new reasons and dates, or deleted);
  - the `app/README.md` dependency line;
  - `persistence-and-security.md` and `data-and-core.md:25` (the bundled SQLite);
  - the release smoke recipe on a minified build, with the result in the PR.
- **Refactor:** none.

### Step H1a — `AppLock`, `AutoLockTimeout` and the authenticator interface. Uses HD2, HD3, HD6
- **Red:**
  - `AutoLockTimeoutTest` (JVM):
    - null parses to `M1`; "0", "30", "60", "300" and "900" parse to their options;
    - "61", "-1", "", " 60", "abc" and a 300-character string give `IMMEDIATELY`;
    - `format` then `parse` round-trips every entry;
    - the entry names and seconds are pinned (a rename or reorder fails).
  - `AppLockTest` (JVM, fake ticker, fake authenticator availability):
    - a new lock is `Locked`;
    - `beginAuth` then `authSucceeded` gives `Unlocked` and calls `onForegroundUnlocked` exactly once;
    - `authEnded(CANCELLED)` gives `Locked`, with the code kept;
    - stop then start with elapsed < timeout stays `Unlocked` and calls `onForegroundUnlocked`;
    - elapsed = timeout and elapsed > timeout give `Locked`, and do not call it;
    - `IMMEDIATELY` relocks after any stop and start;
    - **a stop and start while `Authenticating` changes nothing**, and success afterwards unlocks;
    - a start with no recorded stop (the cold-start replay) leaves `Locked` as it is;
    - no device credential at start gives `Unavailable`; the credential set later and a start give `Locked`;
    - `setTimeout` applies from the next start;
    - moving the wall clock does nothing (the ticker is the only time source).
- **Green:** `security/{AppLock,LockState,AutoLockTimeout,DeviceAuthenticator}.kt`; `app/src/test/.../testing/FakeDeviceAuthenticator.kt`.
- **Refactor:** none. Nothing is wired yet, so the app's behaviour is unchanged.

### Step H1b — Mockup, then the lock gate, the platform prompt and catch-up after unlock. Uses HD2, HD3, HD4, HD5; §12 Q4, Q5
- **First (T0, owner review):** `docs/plans/2026-12-26-m1a-slice-h-hardening-mockups.html` in the Cobalt look, rendered in headless Chrome, with PNGs shown to the owner. It draws:
  - the lock screen: prompting, after a cancel, locked out, "Set a screen lock", and the "Add transaction" button (HD17);
  - the Settings screen with the "Lock after" sheet;
  - the Diagnostics screen, healthy and with a mismatch;
  - the launch-failure screen for each code.

  Build only after the owner approves, and record the decisions here and in the memory.

  *Approved by the owner on 2026-12-27, as drawn:*
  - lock screen: a lock tile, the title "App locked" ("Set a screen lock" when unavailable), and the buttons at the bottom, "Unlock" above "Add transaction";
  - "Add transaction" is **not** drawn until H1d;
  - messages: "Unlock cancelled." / "Too many attempts. Wait a moment, then try again." / "That didn't work. Try again." / "Unlock isn't available right now. Try again.";
  - no screen lock: "Set a screen lock on this phone to open the app." and only "Open security settings";
  - Diagnostics: one row per value, "Refresh" at the end, problems shown with an icon and the warning tone;
  - launch failure: the existing fail-closed layout and warning, with the mockup's explanation for each code.
- **To do, carried from H1a:**
  - On `pft35` and the S24 (PIN, "Immediately"), check whether `ProcessLifecycleOwner` sends `ON_STOP` while the prompt and PIN entry show. If it does not, make `onStop` while `Authenticating` give `Locked(CANCELLED)` and delete the 30 s allowance.
  - `LockGateTest` cases for a prompt that throws and for activity recreation while a prompt is held; each ends `Locked` with the "Unlock" button.
  - `AppLock` has no timeout accessor, if the Settings or container tests need one.
  - There is no `auto_lock_seconds` key constant yet.
  - `Locked(null)` means prompt automatically; `Locked(result)` means show "Unlock" and a message.
- **Red:**
  - `LockGateTest` (Robolectric Compose, fake lock and authenticator):
    - while `Locked`, `Authenticating` or `Unavailable`, the content's text and test tags **do not exist** in the tree;
    - `Unlocked` composes the content;
    - the prompt is requested once per locked episode, on resume;
    - after a cancel, "Unlock" re-prompts;
    - `Unavailable` shows the fixed text and an "Open security settings" action, whose intent is `ACTION_SECURITY_SETTINGS` with no extras;
    - each `AuthResult` shows its fixed string, and the screen holds no app data.
  - `LockRestoreFlowTest` (nav host inside the gate, real Room): open More → Categories → a category form, type a name, relock (stop, then the ticker past the timeout, then start), unlock. The form is back with the text, and Back goes to Categories, then More.
  - `PftRootTest`: the existing cases pass with a granting fake (the route through the lock), plus one case where a denying fake leaves Home absent.
  - `ForegroundCatchUpTest`: every case calls `start()` instead of `onStart(owner)`, and the assertions are unchanged.
  - `AppContainerTest` and the renamed `ContainerLockScanTest`:
    - the container gives `attachLock` one `AppLock`, starting `Locked`, with the stored timeout read (a seeded `auto_lock_seconds = 300` gives `M5`);
    - **catch-up does not run until the lock is unlocked**: with a rule due today, no occurrence row exists after a start while locked, and one exists after unlock;
    - every test source passes `attachLock`.
  - `ManifestHardeningTest`: "the merged manifest requests only `USE_BIOMETRIC`" replaces "requests no permissions", and it fails on any other permission.
  - `MainActivityOpeningTest`: the substituted application supplies the fake authenticator.
- **Green:**
  - `security/PlatformDeviceAuthenticator.kt`;
  - `ui/lock/{LockGate,LockScreen,LockTexts}.kt`;
  - `PftRoot`: the gate and the `SaveableStateHolder`;
  - `PftApplication.authenticator`; `MainActivity` passes it;
  - `AppContainer`: builds the lock, `attachLock`, `attachToProcessLifecycle(lock)`;
  - `AppStart.Ready` and `LaunchState.Ready` gain `lock`;
  - `ForegroundCatchUp.start()`, no longer a `DefaultLifecycleObserver`;
  - the manifest's `USE_BIOMETRIC` and its comment;
  - the strings.
- **Instrumented (on `pft35`, small):** `PlatformDeviceAuthenticatorTest`. With a PIN set (`adb shell locksettings set-pin 1111`), availability is available; with it cleared, unavailable. The prompt itself is checked by hand in the walk-through.
- **Phases:** (1) container, catch-up and manifest with their tests; (2) the gate, the lock screen and restore; (3) goldens (the lock screen states, light and dark); (4) docs.

*As built (H1b):*
- The gate and the prompt appear only **after** the database open: while `Opening`, `PftRoot` draws nothing. HD4 says the open runs while the lock screen shows.
- The carried check "`ON_STOP` during the prompt, with Immediately" needs a selectable "Immediately", so it **moves to H1c**, with the S24 half. On `pft35` (API 35, PIN, no biometric) the prompt is a SystemUI window and the activity was never paused or stopped during it or during PIN entry; the 30 s allowance stays until the S24 is checked.
- For H1c, consider locking at `ON_STOP` itself when the timeout is 0 (still ignored while `Authenticating`).
- `PftRoot` holds the `NavController` above the gate, because navigation-compose 2.8.9's `NavHost` never removes its lifecycle observer (12 observers became 15 after three relocks). It is created only from the first unlock on: a restored controller with no graph saves no back stack, so a second recreation on the lock screen lost the place. The gate's `SaveableStateHolder` still keeps the content's `rememberSaveable` state.
- Device checks on `pft35`, 2026-12-27, debug build:
  - **Passed:** `PlatformDeviceAuthenticatorTest` (and it fails when only `BIOMETRIC_STRONG` is allowed); prompt at cold start; PIN unlocks; cancel shows "Unlock cancelled." and Unlock; Home during the prompt and return shows the same; no relock loop at 1 minute; a return after about 12 minutes is locked, and unlocking keeps the form and typed name; `am kill` in the background comes back locked and returns to the same screen, also after a rotation on the lock screen (typed text is lost); no PIN shows "Set a screen lock", whose button opens the security settings, and setting one brings the prompt back.
  - **Not verified:** "Immediately"; a short trip staying unlocked; no frame of old content on return; the keyboard hiding at a relock; anything on the S24; a biometric.

### Step H1c — Settings and "Lock after". Uses HD6, HD7
- **Red:**
  - `SettingsFlowTest` (nav host, real Room):
    - More → "Settings" opens the screen; "Lock after" reads "1 minute" on a fresh database;
    - choosing "5 minutes" writes `auto_lock_seconds = 300` and **one** `app_setting` audit row, attributed;
    - choosing it again writes nothing;
    - the row then reads "5 minutes", and the `AppLock` passed in now holds `M5`;
    - "Diagnostics" is present (its target lands in H2c, so the row is drawn only when a callback is given);
    - "Version 0.1.0 (1)" is shown.
  - `SettingsViewModelTest`: a write failure (fake service throwing) shows the fixed message, leaves the lock's timeout unchanged and logs `EntitySaveFailed` with a new `EntityKind.SETTING` (its first emitter).
  - Accessibility: each option is announced with its selected state, and each row is at least 48dp.
- **Green:** `ui/settings/{SettingsScreen,SettingsViewModel,SettingsUiState}.kt`; `ui/nav/SettingsRoutes.kt` and `Routes.SETTINGS`; the `MoreScreen` row and `onOpenSettings`; `LogEvent.EntityKind.SETTING` and its sample; the strings.
- **Phases:** ViewModel and state; screen and goldens; docs.

*As built (H1c):*
- **Drift from the Red list:** the Diagnostics row is not drawn in the running app until H2c passes `onOpenDiagnostics`. `SettingsFlowTest` asserts it is absent; `SettingsScreenTest` proves the row with a callback.
- A second choice while a save is in flight is ignored. Choosing the current value writes nothing, enforced in the ViewModel: `SettingsService`'s no-op covers an equal stored value, not an unset key and its default.
- `SettingsService.set` and `lock.setTimeout` run together under `NonCancellable`, so leaving the screen cannot split them.
- The sheet's open flag is `rememberSaveable`. The click is on each `ListItem`, not the section row.
- `PftNavHost` takes a required `lock`, paired with `services` in a private `OpenApp` class for detekt. Other flow tests pass `testing/TestAppLock`.
- **Checked on `pft35`, 2026-12-27, debug build, with "Immediately":** the activity stays resumed during the prompt and PIN entry (no pause or stop), the PIN unlocks and stays unlocked (no relock loop), a cold start keeps the choice and prompts, a cancel shows "Unlock cancelled." without reprompting, leaving from Settings and unlocking returns to Settings, and an open sheet survives rotation. With 1 minute a short trip stays unlocked.
- **Still open, carried from H1b:** the same `ON_STOP` check on the S24 (the 30 s allowance stays until then), and whether to lock at `ON_STOP` when the timeout is 0. These and the other real-phone checks are tracked in PFT-H1e (#179).

### Step H1d — Quick add. Uses HD17
- **Red:**
  - `QuickAddActivityTest` (Robolectric, real Room): with the lock `Locked`, the form is shown; Save writes one transaction and one audit CREATE, then finishes; no balance or earlier payee appears in the tree; opening it with the lock `Unlocked` leaves it `Locked`; before setup, with `Unavailable` and on a failed start there is no form.
  - `AppLockTest`: `lock()` from `Unlocked` gives `Locked`.
  - `LockGateTest`: "Add transaction" starts `QuickAddActivity` and leaves the state `Locked`.
  - `ManifestHardeningTest`: `QuickAddActivity` is not exported, and the launcher activity stays the only exported one.
- **Green:** `QuickAddActivity`; `res/xml/shortcuts.xml` and its manifest `meta-data`; `AppLock.lock()`; the lock-screen button; the strings.
- **Walk-through (`pft35`):** long-press the icon, add an entry without a PIN, open the app: the lock shows, and the entry is there after unlocking.

*As built (H1d):*
- `AppContainer.lockNow()` (new) locks synchronously without waiting for the open; `QuickAddActivity.onStart` calls it, and `QuickAddRoot` calls `lock()` again at each resume.
- Start order, verified against the library by the reviewer (so not on the device to-do list): `ProcessLifecycleOwner` (lifecycle-process 2.8.7, API 29+) dispatches `ON_START` from `onActivityPostStarted`, after `onStart` returns. A lock anywhere in `onStart` is in time; one in a coroutine or an effect is too late.
- Account names only (owner decision in review; PRD decision 40): `AccountPicker(namesOnly)`, passed through `TransactionEditRoute(accountNamesOnly)`, drops the type, issuer and masked digits in quick add. The silent type badge stays. The app's own form is unchanged.
- The activity has its own `taskAffinity` (`.quickadd`), `singleTask` and `excludeFromRecents`: a static shortcut starts with the clear-task flag.
- Blocked states (before setup, no screen lock) are one line and Close; a missing database key or an inconsistent identity shows the existing `DataUnavailableScreen`; any other failure to open still ends the process until H2a. The new copy was not in the approved mockups.
- "Add transaction" is on the lock screen only in `Locked` with a result, not while a prompt is due or showing, nor when `Unavailable`; the handler checks the state again. The reverse order (Add, then Unlock before quick add covers the screen) is unguarded and fails closed.
- "Saved" is a toast. The shortcut has a new adaptive icon, in neither this plan nor the mockup. `shortcuts.xml` repeats the `applicationId` as `targetPackage`, because resources take no placeholder.
- Known edges: a quick add left open and reopened keeps its draft or message; a save that lands in the background shows "Saved" when next forward; in split screen it locks the app beside it.
- **Walk-through on `pft35`, 2026-12-28 (debug build), all passed:** the launcher shortcut starts the non-exported activity (HD17's check), so nothing is exported; it closes back to where it was opened from; quick add has its own task, stays out of recents, locks an app left unlocked without losing its screen, and shows no form with no screen lock. Not checked on a real phone.
- If H2a merges after this, its new `LaunchState` case must be handled in `QuickAddRoot`'s `when`.

### Step H2a — The launch-failure screen (roadmap R-3). Uses HD8. Parallel with H1a..H1c
- **Red:**
  - `StartFailureTest` (JVM): `PreMigrationBackupFailed` gives `BACKUP_FAILED`; the SQLite exception type gives `DATABASE_UNOPENABLE`; `IllegalStateException`, `RuntimeException` and `IOException` give `START_FAILED`.
  - `LaunchViewModelTest`:
    - an opener that throws each type gives `StartFailed(code)` and one `start_failed code=<CODE>` line;
    - a `currentIdentity()` that throws an unexpected exception gives `StartFailed(START_FAILED)`;
    - `IdentityCorrupt` stays `IdentityCorrupt`;
    - a `CancellationException` is rethrown, and nothing logged, when the caller is cancelled; with the caller still active it gives `StartFailed(START_FAILED)` (owner approved, 2026-12-28);
    - **the opener is called once**, even after a second `LaunchViewModel` on the same container (no second open over a failed attempt).
  - `PftRootTest`: each code shows the fail-closed title, its explanation and `Code: <CODE>`.
  - `DataUnavailableScreenTest`: for a failure built from an exception whose message holds a path and a payee, neither appears on the screen.
- **Green:** `ui/startup/StartFailure.kt`; `DataUnavailableCause.StartFailed`; `LaunchState.StartFailed`; the `LaunchViewModel` catch; `LogEvent.StartFailed` and its sample; three explanation strings; the KDoc on `DatabaseStartup`, `AppStart` and `LaunchViewModel` updated ("not turned into a screen yet" goes).
- **Phases:** one build phase (state and screen); goldens (one per code); docs.
- **As built (H2a):**
  - `SQLiteNotADatabaseException` and `SQLiteDatabaseCorruptException` map to `DATABASE_UNOPENABLE`; other SQLite errors map to `START_FAILED`. The first extends `SQLiteException`, not the corrupt exception, so both are named.
  - A version record that cannot be written (`PreMigrationBackup.recordOpened`) throws its own `SchemaVersionNotRecorded`, so it is `START_FAILED`: it happens after the open and migration, where the `BACKUP_FAILED` copy ("did not update anything") would be false. `BACKUP_FAILED` is `backUpIfOlder` only.
  - The mapping is a top-level `internal suspend fun launchState(container)`, using `runCatching` (detekt). It rethrows an `Error`, and a `CancellationException` only when the caller's own coroutine was cancelled (`currentCoroutineContext().ensureActive()`); otherwise that exception is `START_FAILED`. The owner approved this change to HD8 on 2026-12-28.
  - The cause is `DataUnavailableCause.StartFailed(failure)`. `start_failed` is logged once per `LaunchViewModel`, so the app and quick add each log it. Quick add shows the same screen.
  - Six goldens (light and dark per code). The copy follows the H1b mockup.
  - Device (`pft35`, `EncryptedDatabaseTest`, 16 passed): the damaged header was confirmed through `DatabaseFactory.open()`, the wrong and zero keys through SQLCipher `openDatabase` directly; `SQLiteDatabaseCorruptException` was not produced on the device.
  - Also fixed: the fail-closed screen's title, explanation and warning were black on the dark canvas (`KeyUnavailable` and `IdentityCorrupt` too, before this PR).

### Step H2b — Diagnostics reads. Uses HD9, HD10
- **Red:**
  - `DiagnosticsDaoTest` (real Room):
    - on a seeded database (two accounts, one deleted; three transactions, one tombstoned; one each of the other entities), every count equals the live rows, and the tombstoned-transaction count is 1;
    - an empty database gives all zeros;
    - `sqlite_version()` is non-blank;
    - the schema JSON is unchanged.
  - `DiagnosticsReadsTest`:
    - the schema version equals `PftDatabase.VERSION`;
    - the cipher version is null on Robolectric (plain SQLite), so it reads "Not encrypted";
    - the mismatch count is 0 after service writes, and 1 after a direct DAO write that breaks a sum;
    - `lastRun` is null before any run, and after a `start()` holds the counts the run returned;
    - the safety copies count the files in a temp `backups/` (two versions) and report the newest version;
    - nothing is written (the audit row count is the same before and after).
  - `ForegroundCatchUpTest` additions: `lastRun` is set after a run that wrote, a run that wrote nothing and a failed run (`failed = true`).
- **Instrumented (on `pft35`):** `EncryptedDatabaseTest` gains a case where the diagnostics cipher query is non-null on the real file.
- **Green:** `data/diagnostics/{DiagnosticsDao,DiagnosticsCounts}.kt` (registered on `PftDatabase`); `ForegroundCatchUp.lastRun` and `CatchUpRun`; `AppStart.Ready` / `LaunchState.Ready` / `PftNavHost` carry `lastRun`; `ui/diagnostics/DiagnosticsReads.kt`.
- **Refactor:** none.
- **As built (H2b):**
  - `counts()` is one constant query with `sqliteVersion()` beside it on `DiagnosticsDao`; `cipherVersion()` is a top-level function with a constant `PRAGMA` on `openHelper`, because Room's `@Query` takes none. No schema change.
  - An item and a recurring date count only when both the row and its parent are live (deleting a parent leaves them).
  - "Encrypted" is read from the file's header (`data/diagnostics/FileEncryption.kt`, HD10 amended 2026-12-28), null when unreadable. This replaces the Red line above that derives "Not encrypted" from a null cipher version.
  - The size is `pft.db` without its `-wal`. Safety copies count complete `.db` files (`PreMigrationBackup.versionsIn`, also what pruning uses), version 0 ("unknown") included.
  - `lastRun` is held in memory, set for completed and failed runs, not for dropped, cancelled or before-setup starts; `CatchUpRun.at` is null only when the clock failed. It is carried `AppStart.Ready` to `LaunchState.Ready` to `PftNavHost`, and nothing reads it until H2c.
  - `DiagnosticsReads.read()` reads the database parts in one transaction, the package and files on an `io` dispatcher, and the lock values and `lastRun` on the caller's (main) thread; it throws if the database cannot be read. `AppLock` gained `lockAfter` and `currentAvailability()` for it.
  - Device (`pft35`, `EncryptedDatabaseTest`, 18 passed): the real file reads encrypted with a 4.x cipher version, and a plaintext file opened through SQLCipher has a cipher version and reads not encrypted.
  - For H2c: show `encrypted == null` as unknown, label the size "without the log", and publish state on Main.

### Step H2c — The Diagnostics screen. Uses HD9; SEC-5
- **Red:**
  - `DiagnosticsFlowTest` (nav host, real Room, fixed clock):
    - Settings → Diagnostics shows each HD9 group with its numbers;
    - a mismatch above 0 draws the warning tone;
    - Refresh re-reads (a new transaction raises the count);
    - "Not run since the app started" shows before any run.
  - **No-content test:** seed a user "Asha", a device "Pixel 8", an account "HDFC Salary", a payee "Blue Tokai Coffee", a tag "Goa trip", an amount of ₹1,234.56 and a goal "Emergency fund". The whole rendered text of the screen (every node's text and content description, merged) contains none of these strings, no `₹`, no `1,234` and no `/data/`.
  - `DiagnosticsMapperTest` (unit): formatting of the sizes and versions, and null versions.
- **Green:** `ui/diagnostics/{DiagnosticsScreen,DiagnosticsViewModel,DiagnosticsUiState}.kt`; the route `settings/diagnostics`; the Settings row wired; the strings.
- **Phases:** state and mapper; screen and goldens; docs.
- **As built (H2c):**
  - The read's result is `DiagnosticsSnapshot` (it was `DiagnosticsUiState` in H2b). `DiagnosticsUiState` is now `Loading`, `Shown(groups)` or `Failed`, and `DiagnosticsMapper` turns a snapshot into groups of `DiagnosticsValue`s that are put into words when drawn.
  - The screen reads when it is opened and on Refresh only, not on resume. A newer refresh cancels an older read, and `ensureActive()` stops one that ignored it from publishing.
  - Encryption reads "SQLCipher <n>", "Encrypted", "Not encrypted" or "Unknown"; the last two warn. Also warnings: app and file schema differ, mismatches above 0, a failed run or failed rules, no screen lock. Blocked dates do not warn.
  - A run that failed as a whole shows Time, "Failed: The check failed" and Took; its zero counts are left out.
  - The warning symbol (spoken "Warning") comes before the value on every row, unlike the mockup's Schema row.
  - The size is labelled "File size (without log)", in MB of 1,000,000 bytes; counts follow the phone's locale.
  - A failed read shows "Couldn't read diagnostics" and Refresh; nothing about the error is kept or logged.
  - The value goes under its label from `STACK_FONT_SCALE`; rows are not clickable, one node each, on the standard `ListItem`.

### Step H3b — Release signing, the guide and the certificate pin. Uses HD11. Parallel with H1..H2
- **Red (checked by running; output pasted in the PR, since Gradle configuration is not unit-tested here):**
  1. `./gradlew :app:assembleRelease` with no env values succeeds and produces `app-release-unsigned.apk` (`check` is unaffected).
  2. `-Ppft.signRelease=true` with no values fails at configuration, naming all four variables.
  3. With three values set, it names the missing one only; the output holds no value and no path.
  4. With a keystore path that does not exist, it fails with "keystore file not found" (no path printed).
  5. With a throwaway keystore made in the scratchpad (never committed, never wired into the build), it produces `app-release.apk`, and `apksigner verify` passes.
- **Green:**
  - `app/build.gradle.kts`: `signingConfigs.release`, the property gate and the `require` messages, with comments;
  - `docs/guides/release.md` (new): creating the keystore and backing it up offline, the env values, the build command, `versionCode`, the smoke, REL-1, and where to record the certificate fingerprint;
  - `config/release/README.md` (what the pin file is, and that it is filled after the owner's first signing);
  - TECHNICAL.md `:56` wording ("signing is requested with `-Ppft.signRelease=true` and fails closed");
  - the `app/README.md` commands (`:763`).
- **Security review focus:** no secret is printed, read into a file or committed; the `.gitignore` covers `*.jks` and `*.keystore` (check it).

### Step H3c — The release smoke script, the size options and the keep-rule cost. Uses HD12, HD13; §12 Q7, Q8
- **Red:**
  - `tools/release/test_smoke.py`:
    - the logcat filter finds each fatal marker and ignores other pids;
    - it requires exactly one `db_opened`;
    - the `dumpsys window` parser finds `FLAG_SECURE` (`fl=` holds `SECURE`) on the app's window and not on another app's;
    - the certificate parser reads the SHA-256 from `apksigner` output, and the pin check passes on equal values and fails on a different one;
    - with no pin file, it warns and does not fail;
    - every subprocess call is a list, never `shell=True`.
- **Green:**
  - `tools/release/{smoke.py,test_smoke.py,README.md}`;
  - the pre-commit hook `tests-release-tools`;
  - the ABI and locale filters if approved;
  - the keep-rule cost measured and the `proguard-rules.pro` comment updated;
  - the release-APK sizes before and after, per entry, in the PR and in learnings;
  - the smoke run on `pft35` against a debug-key-signed minified build, with its output in the PR.
- **Refactor:** the digest's smoke recipe (`build.md:35`) now points to the script.

### Step H3d — The 50k seeder and the measurement. Uses HD15
- **Red:**
  - `app/src/testDebug/.../dev/LargeLedgerSeederTest` (real Room, n = 300):
    - it writes exactly n transactions, with about 5% transfers as pairs and about 10% itemised;
    - `breakdownMismatchCount() == 0`;
    - every row has an audit CREATE;
    - two runs with the same seed give the same amounts and titles;
    - no seeded text matches a list of the owner's real-looking words (it uses only the fixed word list).
  - `ReleaseHasNoCatalogueTest` still passes (the release twin adds nothing).
- **Green:** `app/src/debug/.../dev/LargeLedgerSeeder.kt`; the catalogue action; `devRoutes(services)` in both twins.
- **Measure** (HD15 method) and record in learnings plus a PRD §9 note ("measured 2026-..: ..."). If any target misses, add the numbers to the P-3 row as its baseline.

### Step H-final — Integrate and run M1a acceptance
1. **Write the feature docs.** `docs/features/security-and-app-lock.md` and `docs/features/diagnostics.md` are written and checked against the emulator.
2. **Run the acceptance walk-through.** Use M1a §11 on `pft35`, with §2.2 row 13 applied: the `run-as` header check on the debug build, everything else on a debug-key-signed release build.
3. **Update the remaining docs.** "As built (H)" goes in the M1a plan; the root README status reads "M1a complete pending acceptance on the phone"; refresh the graph.
4. **Merge.** `feat/m1a-hardening` → `main`.
5. **Hand over the phone install.** The REL-1 review (roadmap R-6) and the owner's signed release are the owner's next steps; they are not a PR here (§12 Q9).

### PR breakdown (incremental — required)

**Target branch.** Base feature branch **`feat/m1a-hardening`**, cut from `main` at `a8225acb` or later. Slice PRs target it from short branches `feat/m1a-hardening-<step>`, and H-final merges it to `main`. H0 (docs) and H-pins (dependency pins, unrelated to the feature and urgent) go straight to `main`.

| PR | Scope (steps) | Target | Depends on | Tier (CLAUDE.md §8) | Why it's independently reviewable |
|----|---------------|--------|------------|---------------------|-----------------------------------|
| H0 | this plan, the owner's answers, the pointers, README wording | `main` | — | T0 docs only | one document |
| H-pins | SQLCipher bump, suppression review | `main` | owner approval (Q1); before 2026-12-31 | **T3** crypto library; ask the owner first (§8) | one version change under the encrypted tests |
| H1a | `AppLock`, `AutoLockTimeout`, `DeviceAuthenticator`, fake | base | H0 | **T3** security boundary, lifecycle ordering | pure rules, nothing wired |
| H1b | mockup (T0, first); gate, lock screen, platform prompt, container wiring, catch-up after unlock, `USE_BIOMETRIC` | base | H1a | **T3** manifest, security boundary, the background writer | one gate on one root |
| H1c | Settings screen, "Lock after" | base | H1b | T2 new screen; an audited setting from untrusted stored text | one screen |
| H1d | quick add: activity, launcher shortcut, lock-screen button | base | H1b | **T3** manifest, a deliberate exception to the lock | one entry point, one form |
| H2a | launch-failure screen (R-3) | base | H0 (parallel with H1) | T2 fail-closed startup mapping; the container's no-retry rule is unchanged and tested | one state and one cause |
| H2b | diagnostics reads, `DiagnosticsDao`, `lastRun` | base | H1b (the reshaped `ForegroundCatchUp`) | **T3** (T2, bumped by `data/`) | reads only |
| H2c | Diagnostics screen | base | H2b, H1c | T2 privacy-critical no-content test | one screen |
| H3b | release signing, the guide, the pin file | base | H0 (parallel) | **T3** signing and secrets handling | build config and docs |
| H3c | smoke script, size options, keep-rule cost | base | H3b, H1b | T2 untrusted device output parsed; build size | one tool and one measurement |
| H3d | 50k seeder (debug), measurement | base | H3c | T2 debug-only writer through real services | one tool and one record |
| H-final | acceptance, docs, slice H → `main` | `main` | H1a–H3d (incl. H1d) | T0 merge, docs | one capability |

That is thirteen PRs, one session each. The parallel tracks after H0 are H1a → H1b → H1c and H1d, H2a, and H3b; H-pins is independent. H2b waits for H1b, H2c for H1c, and H3c for H1b (the smoke sees the lock screen).

**Build phases** (`/orchestrate-pr` step 2: a fresh developer per phase, then docs on Sonnet `medium`):
- **One build phase, then docs:** H1a, H2a, H2b, H3b, H3d.
- **H1b, H1c, H2c:** the phases listed in each step. H1b's mockup is its own session step before the build.
- **H-pins:** one phase, plus the instrumented run on `pft35`.
- **H3c:** script and tests; then the device run and measurement.
- **H0, H-final:** T0, no developer.

## 7. Test plan

**Unit (JVM):**
- `AutoLockTimeout` parsing (fail-closed table, pinned names);
- the `AppLock` rule table: timeouts at, below and above the boundary, authentication in flight, availability changes, the wall clock ignored;
- the `StartFailure` classifier;
- the diagnostics mapper;
- the smoke-script parsers (Python `unittest`);
- the seeder's determinism.

**Integration (app, Robolectric, real in-memory Room):**
- the container builds the lock with the stored timeout, and catch-up does not run while locked;
- the lock gate composes nothing while locked, and restores the screen and the typed text after unlock;
- Settings writes one audited setting and updates the lock;
- each failure code shows its screen and the opener runs once;
- diagnostics counts against seeded rows, the mismatch count, and the no-content assertion;
- the manifest has only `USE_BIOMETRIC`;
- the existing flow tests and `PftRootTest` run through the lock with a granting fake.

**Instrumented (`pft35`, local):**
- device-credential availability with a PIN set and cleared;
- the cipher version is non-null on the encrypted file;
- after H-pins, the encrypted database, migration and FTS tests on the new SQLCipher.

**Scripted (`pft35`):** the release smoke, and the 50k measurement.

**Edge and failure cases:**
- the credential screen stops our activity mid-authentication;
- "Immediately" and a switch back within 700 ms;
- the device time moved forward a day while backgrounded;
- the screen lock removed while the app is backgrounded (then `Unavailable`);
- lockout after too many attempts;
- a tampered `auto_lock_seconds`;
- rotation while locked and while unlocked (no relock, no lost state);
- a failed open followed by a second ViewModel;
- an exception message holding a path;
- a database where a line sum is broken;
- the signing env partly set;
- an APK signed with another key.

**Acceptance criteria → tests**

| AC | Test |
|---|---|
| SEC-2 biometric or device credential | `AppLockTest`, `LockGateTest`, `PlatformDeviceAuthenticatorTest`, walk-through |
| SEC-2 auto-lock after a configurable timeout | `AutoLockTimeoutTest`, `AppLockTest` (boundary, wall clock), `SettingsFlowTest` |
| SEC-2 hidden in recents | `ManifestHardeningTest` (`FLAG_SECURE`), `smoke.py` `dumpsys` check on the minified build |
| SEC-2 no secure credential: fail closed | `AppLockTest` (`Unavailable`), `LockGateTest` |
| Quick add without unlocking (owner, 2026-12-26) | `QuickAddActivityTest`, `LockGateTest`, `ManifestHardeningTest`, walk-through |
| Catch-up only after unlock (slice E note) | `AppContainerTest` (no occurrence while locked) |
| Roadmap R-3 launch failure | `StartFailureTest`, `LaunchViewModelTest`, `PftRootTest`, `DataUnavailableScreenTest` |
| SEC-5 / §9 diagnostics without leakage | `DiagnosticsFlowTest` no-content test, `LogEventShapeTest`, `LoggingScanTest` |
| INT-2 setting change audited | `SettingsFlowTest` (one audit row; none for a no-op) |
| TECHNICAL §3 signing from env, fail closed | H3b run log (five cases) in the PR |
| Signing key permanent (M1a Q4) | `test_smoke.py` pin check, and the smoke run |
| §9 responsiveness measured | H3d measurement record |
| M1a exit (a real month) | H-final walk-through, then REL-1 and the owner's month |

## 8. Security considerations

- **Trust boundary of the lock:** it is a UI gate; the at-rest model is unchanged (HD2). Content is not composed while locked (no accessibility leak). It fails closed with no credential. The monotonic clock defeats changing the device time. The in-flight guard avoids a lock loop without leaving a bypass, because the state is `Authenticating`, never `Unlocked`, until the callback succeeds.
- **Quick add is an exception to the lock:** anyone holding the unlocked phone can add entries and see account, category, tag and budget names. They cannot read balances or history, or edit or delete (accepted by the owner).
- **Untrusted input:**
  - the stored `auto_lock_seconds` parses strictly, and unknown values go to the strictest option;
  - the platform's authentication callbacks are mapped to a fixed enum, and their text is never shown;
  - `dumpsys`, `logcat` and `apksigner` output is parsed as untrusted text by the smoke script, with no `shell=True` and arguments passed as lists.
- **Fail closed:** no credential means locked; any start failure shows the fixed-code screen with no retry; a signed release without all four values fails the build; an unknown certificate fails the smoke.
- **Secrets:** the keystore and passwords stay outside the repo and are never read by agents (protected paths); Gradle error messages name variables only; the certificate fingerprint is public.
- **Privacy:** diagnostics shows only numbers and codes (no-content test); `StartFailed` logs a code only; lock events are not logged; nothing leaves the device (no `INTERNET`).
- **Queries:** the `DiagnosticsDao` SQL is constant with no arguments; the `PRAGMA` fallback is a constant string, and `@RawQuery` stays banned.
- **Android surface:** one new permission, `USE_BIOMETRIC` (normal, justified by SEC-2); one new non-exported activity (`QuickAddActivity`, HD17), no new exported entry, dependency or network. The settings intent is an implicit system action with no extras.
- **Dependencies:** none new in H1..H3. H-pins changes one pinned library under the scan and the encrypted tests.
- **Per PR:**
  - H1b: the security review covers the gate's bypass paths (rotation, process death, the credential activity, the replayed `ON_START`);
  - H2c: the no-content test is the gate;
  - H3b: no value or path is printed;
  - H-pins: the bundled SQLite version is read from the `.so`.

## 9. Documentation updates (all required surfaces)

| Surface | What | Step |
|---|---|---|
| Inline KDoc | every new class and function; `AppContainer` (`attachLock`), `ForegroundCatchUp` (no longer an observer; `lastRun`), `LaunchViewModel`, `DatabaseStartup` and `AppStart` (the failure is now a screen), `MainActivity` (the gate), the manifest comment | each |
| `app/README.md` | `security` (the lock, the authenticator, the timeout), `di` and startup (lock, catch-up after unlock, `StartFailed`), `ui/lock`, `ui/settings`, `ui/diagnostics`, `data/diagnostics`, the manifest posture (`USE_BIOMETRIC`), Configuration (`auto_lock_seconds`, with the stale "nothing reads a setting" line fixed), Dependencies (SQLCipher version), the release commands, the debug seeder | H-pins, H1a–H3d |
| `docs/features/security-and-app-lock.md` (new) | when the app locks, the choices and the default, biometric or PIN, no screen lock means no app, returning where you were, quick add and what it reveals, recents hidden, what the lock does **not** protect (it is not encryption; the SMS receiver in M1b writes while locked) | H1b, H1c |
| `docs/features/diagnostics.md` (new) | what each figure means, what it never shows, the mismatch count, "since the app started", launch-failure codes and what to do | H2a, H2c |
| `docs/architecture/persistence-and-security.md` | the app-lock model section (`:6` promises it), the launch-failure row in "Fail closed", "Corruption handling" (`:259-260`: now a screen), the bundled SQLite | H-pins, H1b, H2a |
| `docs/architecture/overview.md` | startup with the lock; the one background writer gated on unlock | H1b |
| `docs/architecture/code-structure.md` | `security/` additions, `ui/lock`, `ui/settings`, `ui/diagnostics`, `data/diagnostics`, `tools/release`; the `ui/startup` row | H1a, H1b, H1c, H2b, H2c, H3c |
| `docs/guides/release.md` (new) and `docs/guides/local-setup.md` | the release procedure (HD11); the emulator PIN for walk-throughs | H3b, H1b |
| `docs/TECHNICAL.md` | `:56` signing wording | H3b |
| `docs/PRD.md` | the SEC-2 quick-add exception (H0); roadmap R-3 status (H0, then "Done" at H-final); a §9 note with the measured numbers; P-3's baseline if missed | H0, H3d, H-final |
| `docs/plans/2026-10-28-m1a-core-ledger.md` | pointer (H0); "As built (H)" (H-final) | H0, H-final |
| `docs/learnings/README.md` + digest | an entry per PR. Digest lines: the lock is the process observer and the catch-up trigger (`compose-ui.md` / `data-and-core.md`); set a PIN on `pft35` for walk-throughs (`process.md`); signing is requested with `-Ppft.signRelease=true` and the smoke script replaces the recipe (`build.md`) | each |
| `tools/release/README.md`, `config/release/README.md` (new) | usage, what it checks, the pin | H3b, H3c |
| Root `README.md` | status wording (H0), the signed-release command (H3b), status at H-final | H0, H3b, H-final |

There are no `core/*/README.md` changes (core is untouched) and no data-model or ER diagram change (no schema change).

## 10. Risks & mitigations

| Risk | Impact | Mitigation |
|---|---|---|
| The credential activity stops ours and "Immediately" relocks in a loop | the app cannot be unlocked | the `Authenticating` guard (HD2), its own `AppLockTest` case, and the walk-through with "Immediately" |
| The saveable state does not restore the nav back stack in the gate | unlock lands on Home and loses typed text | `LockRestoreFlowTest` proves it in H1b; if it cannot pass, ask the owner whether to accept "unlock opens Home" (§12 Q4) before going further |
| A stale frame shows for a moment on return before the lock state applies | content visible briefly to the person who opened the app | the state changes at `ON_START`, before the next frame; recents are already blank (`FLAG_SECURE`); checked on the emulator |
| The suppressions lapse on 2026-12-31 before H-pins merges | every PR's dependency scan fails | H-pins is first and needs only Q1; if it is late, a one-line expiry extension with the same reason is its own tiny PR |
| The Kotlin CVE suppression lapses on 2027-01-31; the toolchain bump plan is not written | the scan fails mid-slice | outside H; flagged to the owner (§12 Q9) for a separate architect plan in January |
| The SQLCipher bump changes behaviour (key derivation, FTS) | an existing database cannot be opened | the encrypted database, migration and FTS tests on `pft35` against a v11 database made with 4.7.2; the pre-migration backup exists; owner approval first |
| Release signing leaks a value in a Gradle error or a log | secret exposure | messages name variables only (H3b case 3); review focus; never `--info` output in a PR |
| The owner loses the keystore | no update can ever be installed, and the data is stuck on the old app | the guide requires an offline backup; the export (D-2/D-3) before any key change (M1a Q4) |
| An ABI filter drops the spouse's phone's ABI | the app does not install there | Q7 asks for both phones' ABIs first; the filter is release-only |
| A debug build installed on a phone, or the seeder run on real data | test rows in the owner's ledger | the seeder is debug-only; release and debug signatures differ, so a debug install over the owner's release fails; the guide says to seed on the emulator only |
| The H3d measurement misses ~200 ms | the acceptance verdict is unclear | record it, the owner decides (accept, or P-3 before the phone); H does not optimise (CLAUDE.md §3.9) |

## 11. Rollout & verification

1. **After each PR:** `check --no-build-cache` is green through `runner.py start`, with coverage ≥ 90% on the `core` modules (unchanged).
2. **H-pins:** the encrypted tests on `pft35` pass against a v11 database written by the old version; `dependencyCheckAggregate` is green; the smoke recipe passes on a minified build; the bundled SQLite version is recorded.
3. **After H1b..H2c on `pft35` (debug build, PIN 1111 set, `tools/agent/ui.sh`):**
   - a cold start shows the lock prompt; entering the PIN opens Home; a recurring rule due today has its date only after the unlock;
   - Home during the prompt, return: expect "Unlock cancelled." and Unlock;
   - screen-record a return after more than 1 minute: no old frame (`FLAG_SECURE` blanks the app in a recording, so on a phone also film the screen with a second camera);
   - Home, wait 30 s, back: no lock. Wait 70 s: locked. Unlock: the same screen, with a half-typed transaction title kept;
   - set "Immediately", leave and come back: locked. Unlock with the PIN (the credential screen does not loop);
   - rotate while locked and while unlocked: no change of state;
   - remove the PIN (`locksettings clear --old 1111`), come back: "Set a screen lock". Set it again: the prompt;
   - change the device date a day ahead while backgrounded with 5 minutes set and return within 5 minutes: no lock (monotonic);
   - More → Settings → Diagnostics: v11, encryption reads encrypted from the file's header, never "Not encrypted" or unknown (check this value: a SQLCipher version beside it proves nothing about the file, HD10), counts plausible, mismatch 0, the last recurring check shown; no name or amount visible;
   - force a launch failure on a throwaway emulator profile (a debug build with a corrupted header on a copy): `DATABASE_UNOPENABLE` with no path.
4. **H3b/H3c:** the five signing cases; the smoke script passes on a debug-key-signed release APK; sizes recorded.
5. **H3d:** 50k seeded, measured on the minified build, numbers recorded.
6. **H-final:** the M1a §11 walk-through (with §2.2 row 13) on a debug-key-signed release build; the feature docs match the emulator; the graph is refreshed.
7. **Then (owner):** the REL-1 review (roadmap R-6), the owner signs a release with their key, commits the certificate pin, sideloads, and runs one real month (the M1a exit criterion).
8. **Rollback:** each PR reverts on the base. After H-final, reverting the lock leaves an unused `auto_lock_seconds` row (harmless). H-pins reverts to 4.7.2 only if no database has been opened by the new version since. SQLCipher 4.x keeps the file format, but this is checked before any revert; a forward fix is preferred.

## 12. Open questions

**Answered by the owner on 2026-12-26:** Q1 upgrade (this is also the CLAUDE.md §8 approval for H-pins); Q5, Q6, Q9 yes; Q7: the phones are a Galaxy S24 and a Pixel 9a, both `arm64-v8a`, so the ABI filter and English-only resources go ahead; Q8 keep. Q2..Q4 were not answered and take their defaults. Q10 confirmed: diagnostics contents as in HD9.

Each question has a recommended default. H0 records the owner's answers; H-pins needs only Q1, and H1b's build waits for Q5's mockup review.

| # | Question | Recommended default |
|---|---|---|
| Q1 | **SQLCipher bump now** (the old M1a Q8): move sqlcipher-android 4.7.2 to 4.10.0 or the newest 4.x (bundled SQLite ≥ 3.50.2, removing CVE-2025-6965) as a pins-only PR to `main` before the two scanner suppressions lapse on 2026-12-31, and renew or drop those suppressions with fresh reasons? | **Yes**, as H-pins, first |
| Q2 | **Lock choices.** The lock is always on (it cannot be turned off). "Lock after" offers Immediately, 30 seconds, 1 minute (default), 5 minutes and 15 minutes, counted from when the app goes to the background (no idle timeout while you are using it)? | **Yes** |
| Q3 | **Settings screen** under More ("Settings · App lock and diagnostics"), with Security ("Lock after") and About (Diagnostics, version); AP1 later adds Appearance to it? | **Yes** |
| Q4 | **After unlocking, return to where you were**, including half-typed text, rather than to Home? | **Yes** (falls back to asking again if it proves infeasible, §10) |
| Q5 | **An HTML mockup** of the lock screen states, Settings, Diagnostics and the launch-failure screen for your review before H1b's build? | **Yes** |
| Q6 | **Signing on request only:** a signed release needs `-Ppft.signRelease=true` plus the four values and fails closed without them, while a plain `assembleRelease` stays unsigned for `check`; and the release certificate's SHA-256 is committed so the smoke check refuses an APK signed with any other key? | **Yes** |
| Q7 | **APK size:** ship the release for `arm64-v8a` only (removing three of SQLCipher's four native libraries), if both your phone and your spouse's are 64-bit ARM; and English-only resources (about 141 KB less)? Please confirm both phones. | **Yes to both**, once both phones are confirmed |
| Q8 | **Keep SQLCipher's broad R8 keep rule** (a wrong narrowing fails only at runtime inside native code), measuring and recording what it costs instead of narrowing it as the M1a plan suggested? | **Keep** |
| Q9 | **Order and the release gate.** Slice H goes before slice I (Cashew import); the REL-1 review method (roadmap R-6: research note plus its own plan) is written in parallel with slice H, and the first phone install waits for it. Do you want the Cashew import (I1) before you start the real month on the phone, which would also hold the install? Separately, the Kotlin toolchain bump (scanner suppression ends 2027-01-31) needs its own plan in January. | **H now, R-6 in parallel, phone install after R-6; I1 after H** (say if the import must come first) |
| Q10 | **Diagnostics contents** as in HD9 (versions, encryption, row counts, mismatch count, last recurring check this session, safety copies, file size, lock setting), with no export or share button (that is P-1)? | **Yes** |
