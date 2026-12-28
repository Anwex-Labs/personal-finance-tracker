# Persistence and security

How the app database is encrypted, where its key lives, what happens when the key is lost, and how
a migration is protected. Built in slice A4b (plan `docs/plans/2026-10-28-m1a-core-ledger.md`,
decision 9; PRD SEC-1, INT-2, INT-5). Tables and conventions are in [data-model.md](data-model.md);
the app lock is described under *App lock* below.

## The pieces

```
PftApplication.container (AppContainer)          di/AppContainer: open() once, on Dispatchers.IO (A5b)
  DatabaseStartup.open(DatabaseFactory.forApp)   data/DatabaseStartup, data/DatabaseFactory
    DbKeyManager.useKey { key -> ... }           security/DbKeyManager (wraps/unwraps the key)
      PreMigrationBackup.backUpIfOlder()         data/PreMigrationBackup
      PftDatabase.create(ctx, "pft.db", SQLCipher factory(copy of key))   data/PftDatabase
      database.openHelper.writableDatabase       migrations + audit triggers run here
      PreMigrationBackup.recordOpened()          after the open, on every open
  Ready(db)  ->  AppServices(db, EpochMillis.clock())  ->  the app
  KeyUnavailable(reason)  ->  AppStart.KeyUnavailable  ->  DataUnavailableScreen(KeyUnavailable(reason))
  LaunchViewModel then reads the identity: LedgerError.IdentityCorrupt  ->  DataUnavailableScreen(IdentityCorrupt)
  any other Exception from the open or that read   ->  DataUnavailableScreen(StartFailed(code))
```

**Where the open runs (A5b).** `AppContainer.open()` is the only caller of `DatabaseStartup.open` in the
app. It runs it on an IO dispatcher, so SQLCipher's key derivation, the backup copy and any migration
never block the main thread, and the caller suspends instead of blocking. The first call starts the open and
every other caller, concurrent or later, shares its one result, so there is never a second open (or a
second database object) over the same file. The open belongs to the container, not to the first caller,
so a screen that goes away mid-open does not abort it. The container does not retry a failed open. M1b's
SMS receiver will call the same `open()`; it must still respect the credential-encrypted-storage item
below. The services are built on a millisecond clock (`EpochMillis.clock`), so every stored time is exact.

## SQLCipher

`pft.db` is a Room database over SQLCipher 4.17.0 (`net.zetetic:sqlcipher-android`, which bundles
its own SQLite). Room talks to it through `SupportOpenHelperFactory`, so the DAOs, migrations and
triggers are unchanged. The key is 32 random bytes handed to SQLCipher as its passphrase. The file
has no readable header and none of its content is visible; it runs in WAL mode, so `pft.db-wal` and
`pft.db-shm` sit next to it (the log is encrypted too).

The Room 2.7.1 and sqlcipher-android 4.17.0 pairing is proven on the emulator by the instrumented
`EncryptedDatabaseTest` (see the app README for how to run it): the file does not start with
`SQLite format 3\0`, a wrong key and an all-zero key do not open it, and a fresh `DbKeyManager`
plus a fresh `PftDatabase` reopen it with the managed key.

**Bundled SQLite.** sqlcipher-android 4.17.0 carries SQLite **3.53.3**, read from
`libsqlcipher.so` itself. OWASP dependency-check cannot see inside the native library, so its report
says nothing about the engine or the crypto library in it; check both by hand when the pin moves. The
move from 4.7.2 (SQLite 3.49.1) removes two engine problems:

- CVE-2025-6965, fixed in SQLite 3.50.2 (it needs crafted SQL, which the app never runs: its
  statements are static and parameterised).
- The [WAL-reset bug](https://www.sqlite.org/wal.html), fixed in SQLite 3.51.3: two connections
  writing or checkpointing a WAL database at the same instant could corrupt it. SQLite calls it
  rare, but this database runs in WAL mode with pooled connections, and it needs no hostile input.

**Crypto provider: LibTomCrypt, not OpenSSL.** From 4.14.0 the Community Android package is built on
LibTomCrypt 1.18.2
([Zetetic's release notes](https://www.zetetic.net/blog/2026/03/17/sqlcipher-4.14.0-release/));
4.7.2 used OpenSSL. So every release with the WAL fix also changes the provider (owner accepted,
2026-12-27). The file format did not change: a database written by 4.7.2 opened, searched and took
new rows under 4.17.0 on the emulator, and 4.7.2 then read what 4.17.0 had written. Compiled into the
library are AES, SHA-1/256/512, HMAC, PBKDF2, CBC and the Fortuna generator seeded from
`/dev/urandom`; there is no DER/ASN.1 code, so CVE-2019-17362 is not compiled in, and AES is table-based
C, an acceptable side-channel risk for encryption at rest (checked in the arm64 `.so`, 2026-12-27).
`EncryptedDatabaseTest` pins the SQLite floor and the provider.

**The cost is open time.** `db_opened` on the `pft35` emulator, same database, median of the cold
starts: 88 ms with 4.7.2 and 297 ms with 4.17.0 in release builds; 153 to 179 ms and about 370 ms in
debug builds.

- **That times the first connection only.** Each later pooled WAL reader repeats the passphrase key
  derivation (PBKDF2). The pool allows up to 10 and about 4 are likely (not measured), so the first
  screen content waits longer than the log line shows.
- **Every cold process pays it,** including M1b's SMS receiver and WorkManager jobs.
- **Likely cause (not profiled):** 4.7.2's arm64 library uses the processor's AES and SHA instructions
  and 4.17.0's has none. AES-CBC and HMAC, which every page read and write uses, are plain C too, and
  there is no 4.7.2 read-throughput baseline.
- **Not measured:** the owner's phones. Slice H3 should time first content, and search and list at 50k.

**Why not the newest (4.22.0).** From 4.18.0 the AAR requires `compileSdk` 36 or 37, and AGP 8.7.3
cannot compile against either. 4.17.0 is the newest release without that floor; going further is a
toolchain bump with its own plan. 4.17.0 brings `androidx.sqlite` 2.6.2 (Room 2.7.1 asks for 2.5.0).

**Temporary files.** 4.17.0's native library calls `ActivityThread.currentApplication().getCacheDir()`,
a non-SDK interface, to set `SQLITE_TMPDIR`. It is built with `TEMP_STORE=2`, so temporary tables and
sort spills stay in memory and nothing lands in that directory unless a `PRAGMA temp_store` changes it
(the app sets none). `pft35` logged no hidden-API line for the call; check `logcat | grep -i hiddenapi`
when smoke-testing on real hardware.

## The key and the KEK

- The **database key** is 32 bytes from `SecureRandom`, created on first run.
- It is stored only **wrapped**: AES-256-GCM under a **key-encryption key (KEK)** that lives in the
  Android Keystore under the alias `pft_db_kek` (hardware-backed where the device has it). The raw
  key exists in memory only while the database is open.
- The wrapped key is the file `noBackupFilesDir/pft_db_key.bin`. `noBackupFilesDir` is excluded
  from cloud backup and device transfer by definition (and the manifest sets `allowBackup=false`
  and data-extraction rules that exclude every domain).
- The KEK is **not user-authentication-bound** (`setUserAuthenticationRequired(false)`) and does not
  require an unlocked device. This is deliberate: M1b's SMS receiver must write transactions while
  the phone is locked and the app lock is on. The app lock is a UI gate; at-rest protection comes
  from SQLCipher plus the hardware-backed KEK. The trade-off: anyone who can run code as the app
  can get the key, which is the same as for any app-private secret; an attacker with only the file
  (a copied data partition, a backup) gets nothing, because the KEK never leaves the Keystore.

### Wrapped-key file format, version 1

```
offset  size  field
0       4     magic "PFTK"
4       1     format version (1)
5       1     IV length (12)
6       12    AES-GCM IV, chosen by the cipher
18      48    AES-GCM ciphertext of the 32-byte key, followed by the 16-byte tag
```

Exactly 66 bytes. The first 6 bytes are also the GCM additional authenticated data, so an edited
header fails authentication. Decoding never guesses: any other length, magic, version or IV length
is "malformed". A later format gets version 2 and a migration; version 1 is never silently
reinterpreted.

The file is written to a temp file, synced, renamed over the final name (atomic) and the directory
is then synced.

## Fail closed

The decision is made inside `DbKeyManager` from what is on disk, never from a caller's flag.

| On disk | What happens |
|---|---|
| no key file, no `pft.db` | First run: create the KEK, create and wrap the key, write the file, read it back, hand it out |
| key file, valid, KEK present | Unwrap and hand out |
| key file, wrong length/magic/version | `DbKeyUnavailable(KEY_FILE_MALFORMED)` |
| key file, KEK missing from the Keystore (reinstall, factory reset, restored from backup) | `KEK_MISSING` |
| key file, KEK present but the Keystore fails or the KEK was invalidated | `KEK_UNUSABLE` |
| key file edited, or wrapped by a different KEK | `KEY_FILE_AUTH_FAILED` (GCM tag mismatch) |
| `pft.db` exists, key file does not | `KEY_FILE_MISSING` (a new key would orphan the data) |
| key file cannot be read or written | `KEY_FILE_IO` |

On any of these the app shows `DataUnavailableScreen` (plain explanation, a warning not to clear
storage or uninstall, and the fixed reason code). It **never** generates a replacement key,
creates a new database over existing data, or deletes a file to recover. There is no "reset"
button. `DbKeyUnavailable` carries a fixed reason and a class name only: no path, and the
underlying exception is not chained, because Keystore and I/O messages name paths and providers.

**An inconsistent identity (A5b).** The same screen, with its own explanation and `Code: IDENTITY_CORRUPT`,
is shown when the database opens but the stored identity does not add up (`current_device_id` names a
device, or a device names a user, that does not exist; `LedgerError.IdentityCorrupt`). It is a
fail-closed row of the same table: the app never treats a damaged database as a new install, so no
Setup is offered and nothing is created or overwritten. `LaunchViewModel` logs one `identity_corrupt`
line (no fields).

**A failed start (PFT-H2a).** Any other `Exception` from `AppContainer.open()` or from the identity read is also a
fail-closed row: `LaunchViewModel` maps it through `StartFailure.of` to `LaunchState.StartFailed`, and the same screen
shows that code's explanation. Quick add shows it too.

| Thrown | Code |
|---|---|
| `PreMigrationBackupFailed` | `BACKUP_FAILED` |
| SQLCipher's `SQLiteNotADatabaseException` (wrong key, damaged header) or `SQLiteDatabaseCorruptException` (damage found later) | `DATABASE_UNOPENABLE` |
| anything else, other SQLite errors such as a full disk included | `START_FAILED` |

`SchemaVersionNotRecorded` (the version record could not be written, a full disk for one) is in the last row on
purpose: it is thrown after the database opened and migrated, on any open, so `BACKUP_FAILED`, which says nothing was
updated, would be false.

An `Error` is not mapped: it propagates. A `CancellationException` propagates only when the caller's own coroutine was
cancelled; one thrown by the open or the identity read while the caller is still active is `START_FAILED`, so the app
cannot stay on the opening screen with nothing logged. `LaunchViewModel` logs one
`start_failed code=<CODE>` line (once per ViewModel, so the app and quick add each log their own) and keeps nothing
else of the failure. There is no retry of the open: the container keeps a failed open for the life of the process.
The identity read is not kept, so a new `LaunchViewModel` in the same process reads it again. Nothing is deleted,
replaced or rekeyed.

**Residual risk: a power cut before the directory sync.** On first run the key file is renamed into
place and the directory is then fsynced. If power is lost between the rename and the directory
sync, the file's directory entry may not survive. By then no database exists yet (the key is created
before `pft.db`), so the next start simply creates a fresh key and database. The only way the
entry can be lost *after* `pft.db` exists is a failure of the storage itself; in that case the
rule above applies and the app ends in `KEY_FILE_MISSING`, never in a new key over existing data.

**Open item for M1b: credential-encrypted storage.** `noBackupFilesDir` (like `getDatabasePath`)
is credential-encrypted storage: it is unreadable after a reboot until the user first unlocks the
phone (Direct Boot). The SMS receiver must not assume it can open the database before that first
unlock; M1b has to either wait for `ACTION_USER_UNLOCKED` or queue to device-protected storage. Not
needed in M1a (the only entry points are the two activities, which need an unlocked phone).

## App lock (PFT-H1a, PFT-H1b)

A **UI gate, not crypto** (plan HD2). The database is opened, and its key used, whether or not the app is unlocked.

```
AppContainer.open()  reads auto_lock_seconds, builds one AppLock, attaches it to ProcessLifecycleOwner
PftRoot  Ready  ->  LockGate(lock, DeviceAuthenticator) { PftNavHost }
AppLock  Unlocked and in the foreground  ->  ForegroundCatchUp.start()
```

- **States:** `Locked(lastResult)`, `Authenticating`, `Unlocked`, `Unavailable`. A new process is `Locked`. Only a
  success while a prompt is showing unlocks. The lock is process-scoped, so recreating the activity never relocks.
- **Content:** composed only while `Unlocked`, so there is no semantics tree behind the lock.
- **Place kept:** `PftRoot` holds the `NavController` above the gate (the back stack), from the first unlock on; the
  gate's `SaveableStateHolder` holds what the content keeps in `rememberSaveable`. Not earlier: a restored controller
  that has no graph yet saves no back stack. Not inside the gate: navigation-compose 2.8.9's `NavHost` never stops
  observing the activity for a controller, so each unlock would have left one behind.
- **Time:** `SystemClock.elapsedRealtime()` (counts deep sleep), never the wall clock.
- **Prompt:** the platform `BiometricPrompt` with a strong biometric or the device credential; permission
  `USE_BIOMETRIC`. Outcomes are a fixed enum; platform text is never read, shown or logged. Lock events are not logged.
- **Fail closed:** no secure screen lock means `Unavailable`; a container built without an availability check never
  unlocks; an unrecognised stored timeout means "Immediately"; a prompt that throws is a failure.

**Quick add (PFT-H1d, plan HD17), the one way past the gate.** `QuickAddActivity` (not exported, `FLAG_SECURE`, its
own task, out of recents, no `showWhenLocked`) hosts the create-mode transaction form alone, so it shows account,
category, tag and budget names and no balances or past entries (an account is its name alone: no type, issuer or
masked digits). It never unlocks: it calls `AppLock.lock()` (through `AppContainer.lockNow()`) synchronously in
`onStart`, which closes an app left unlocked in the background before the process lifecycle's start (dispatched after
`onStart` returns) could run the catch-up, and again at each resume. It reads nothing from its intent, and
shows no form before first-run setup, with no screen lock, without the database key or with an inconsistent
identity. Its write is audited like any other.

**What it does not protect.** Anyone who can run code as the app, or who knows the phone's credential, is not stopped.
The KEK stays unbound from authentication (above), so encryption at rest does not depend on the lock. A removed screen
lock is noticed at the next start or prompt, not while the app stays on screen (split screen).

**On the `pft35` emulator (API 35, PIN):** the prompt is a SystemUI window, and the activity was not paused or stopped
while it or the PIN entry showed. The prompt appears at the first resume, and after real process death the app is
locked and returns to the same screen.

**Open, not verified on a device:** the same `ON_STOP` question on the S24 (on `pft35` with "Immediately", selectable
since PFT-H1c, the activity stays resumed during the prompt; if the S24 also sends none, the 30 s allowance should go); whether to lock at `ON_STOP` itself when the timeout is 0; that no frame of old content is drawn on return; that the keyboard hides at a
relock; a biometric unlock.

## The key array and SQLCipher (a trap)

`DbKeyManager.useKey` zero-fills its array when the block ends. SQLCipher's
`SupportOpenHelperFactory(byte[])` does **not** copy that array: it keeps the reference, hands it
to the open helper, and the helper uses it **lazily**, at the first open and again for every
connection it opens afterwards (each pooled reader in WAL mode is re-keyed with it). Passing the
managed array straight in would therefore key later connections, and on a first run the creation of
the database file itself, with 32 zero bytes: a database "encrypted" with a publicly known key.

`DatabaseFactory` therefore:
1. opens the database **eagerly**, inside the key block, so migrations and key failures happen at a
   known point;
2. gives SQLCipher its **own copy** of the key, which lives as long as the database (the process,
   for the app's one database) and is wiped only if the open fails.

Wiping that copy after a successful open was tried and breaks every later connection with
`SQLiteNotADatabaseException: file is not a database`; `EncryptedDatabaseTest.laterConnectionsAreKeyedToo`
guards the assumption. Native SQLCipher keeps its derived key in memory for an open database anyway,
so this adds one array to a residual that cannot be removed. The all-zero-key test shows that a
database created through `DatabaseFactory` does not open with 32 zero bytes.

## Pre-migration backup (INT-5)

Before Room runs a migration, `PreMigrationBackup` copies the **still-encrypted** database file to
`noBackupFilesDir/backups/pre-migration-v{n}.db`, where `n` is the **old** schema version (the
version the copy holds). It keeps the newest three. The last-opened schema version is recorded in
`noBackupFilesDir/pft_schema_version` (a single integer) after each successful open. If that write fails, the start
fails with `START_FAILED` (`SchemaVersionNotRecorded`), though the database may already be migrated.

- **Why a file and not a setting.** The version must be known before the database opens, and a
  SQLCipher file cannot be read without opening it, so it cannot be in the database (CLAUDE.md §3.5
  puts runtime-varying values in the database, but this one is needed before the database exists).
  It is non-secret; if it is lost or damaged the effect is an extra backup (`v0`, "unknown"), never
  a missing one.
- **WAL.** The database is not open at backup time and SQLCipher cannot checkpoint without the
  key, so `pft.db-wal` is copied alongside as `pre-migration-v{n}.db-wal`, written first; the `.db`
  rename is the commit point. If the `.db` copy fails, the log copy just written is deleted, so no
  orphan is left, and `prune()` also deletes any `-wal` copy whose `.db` is absent (for example after
  a crash between the two copies). To restore, put both files back under the database's name and open
  with the key; SQLCipher replays the log. On the emulator a force-stopped app really leaves tens of
  KB of committed data in the `-wal` file, so a copy of the `.db` alone would be stale.
- **Never overwritten, never the key.** An existing backup for a version is kept (a crash after a
  migration committed but before the version was recorded must not replace the true copy). Only the
  database and its log are read: the wrapped key file is never copied.
- **Private.** The directory is `rwx------` and the files `rw-------`, set explicitly and checked on
  the emulator. It is under `noBackupFilesDir`, outside backup and device transfer. A backup is as
  encrypted as the original and useless without the wrapped key and the Keystore KEK.
- **Fail closed.** If a needed backup cannot be made, `PreMigrationBackupFailed` ends the start
  before the database is opened (and migrated), on the fail-closed screen with `BACKUP_FAILED`.
- **When nothing is copied.** Fresh install, equal versions, or a stored version newer than the app
  (Room refuses a downgrade by itself).

### Migrations on the encrypted file (`EncryptedMigrationTest`)

The first real migration (v1 to v2, `account`) is proven on the encrypted file, on the `pft35`
emulator, by the instrumented `EncryptedMigrationTest` (not part of `check`). The recipe, which each
later migration re-runs without edits because the test targets `PftDatabase.VERSION`:

1. Create the managed key (`DbKeyManager`, own Keystore alias and directory) and take **a copy** of it.
2. Build a **version 1** file with SQLCipher directly and that copy: every table and index statement
   and the `room_master_table` identity row from the exported `schemas/.../1.json` (read from the test
   APK's assets), `PRAGMA user_version = 1`, one user row. Never hand SQLCipher the array `useKey`
   zero-fills (learnings 2026-10-30).
3. Write `1` to the schema-version record, so the next start sees a migration is due.
4. Open through `DatabaseFactory` (the real path: key, backup, eager open).
5. Assert: `backups/pre-migration-v1.db` exists and does not start with `SQLite format 3\0`; the
   database is at `PftDatabase.VERSION`; the user row survived; the audit triggers are all present; an
   account row can be written and read back. The test fails with "A migration from 1 to 2 was
   required but not found" when the migration is missing from `Migrations.ALL`.

The v1 file is built from the exported JSON instead of with Room's `MigrationTestHelper` because the
helper needs `room-testing` on the instrumented runtime classpath, which means new dependency-lock
entries and checksums for artifacts the test APK has never resolved.

## Full-text search input

Search text is the one place typed text reaches a SQL `MATCH`, so it is handled as hostile (slice C D6).

- **Sanitise, then bind.** FTS4's query language has operators and column filters, and a malformed
  expression throws. Typed text is therefore never passed through: core's `SearchText.toMatchTerms` keeps
  letters, digits and combining marks, splits on everything else (quotes, stars, brackets, colons, NUL), keeps
  at most 8 words of 32 characters, and returns each word as a quoted prefix phrase `"word*"`. Inside quotes
  `OR`, `NEAR` and a typed `title:` are plain words. Each term is bound with `?` as its own `MATCH`, ANDed in
  SQL, once per index it is matched against. No text is concatenated into SQL: the filter queries are
  `@RawQuery` methods, and the text reaches them as a bound argument, while the SQL string holds only fixed
  fragments and placeholders.
- **Why `:` must go.** FTS4 lets an in-query `col:` override a column-restricted `MATCH` (probed:
  `title MATCH 'description:rent'` matches a description). The sanitiser removing `:` is what makes
  `titleText`'s restriction to the title hold; the column restriction alone would not.
- **Scripts.** `unicode61` treats combining marks as separators, so the Devanagari marks are declared token
  characters (`tokenchars=`) on both indexes and a Devanagari word is one token. Only Devanagari: other Indic
  scripts need the same treatment and a drop, recreate and `rebuild` migration.
- **The column is not input.** Which column a `MATCH` is limited to (`title MATCH ?`, `description MATCH ?`) is a
  fixed fragment picked by an enum in `TransactionQuerySql`.
- **Fail closed.** A text filter that is not null but has no word left (blank, punctuation only, or all
  hostile characters) adds a condition that is never true: no matches, never "no filter". `null` is the only
  way to say "no text filter".
- **Bounded.** `TransactionFilter` refuses text over `LedgerLimits.MAX_SEARCH_TEXT_LENGTH` (256) with a
  message that names no text.
- **No text in logs or errors.** Search text, titles and notes appear in no log line and no exception
  message.
- **Engine.** The same queries run on the framework SQLite (Robolectric) and on SQLCipher
  (`EncryptedFtsTest`). The bundled SQLite and the reachability of FTS CVEs are recorded in the PR.

## Audit triggers

`audit_entry` is append-only: `BEFORE UPDATE`/`BEFORE DELETE` triggers abort with a fixed message
(`AuditTriggers`). `PftDatabase.create` attaches a callback that re-installs them on every open,
so a lost or replaced trigger is repaired. On the encrypted file this is covered by
`EncryptedDatabaseTest` (installed, enforced for UPDATE and DELETE, repaired after a drop and
reopen). Tamper-resistance against someone holding the key is out of scope.

## What logs may contain

Nothing in this layer logs key material, amounts, payees, message text or account identifiers.
`DbKeyUnavailable`, `PreMigrationBackupFailed` and `SchemaVersionNotRecorded` carry fixed messages and codes.

The app logs only through `SafeLog.event(LogEvent)` (A5a). A `LogEvent` can hold only numbers,
booleans, enums and durations, so no text can reach logcat. `DatabaseStartup.open` writes
`db_opened schema=<n> ms=<n>` or `db_key_unavailable reason=<code>` and nothing else about the open (no path,
key or exception text). Direct `android.util.Log` is banned by detekt `ForbiddenImport` (one exception,
`SafeLog.kt`), and `LoggingScanTest` rejects `println`, `System.out/err` and `printStackTrace` in
`app` and `core` sources. Details: `app/README.md` "`log`". SQLCipher itself logs one line
per connection, `Database keying operation returned:<code>` (the status, never the key), at INFO. At ERROR it also
logs `Failed to open database '<path>'.` with the throwable on any failed open, and `Corruption reported by sqlite on
database: <path>` on corruption. Those lines hold the app-private database path and SQLite's own error text, no user
content, and predate PFT-H2a. Silencing SQLCipher's logger is a possible follow-up, not done.

## Corruption handling

SQLCipher's `DefaultDatabaseErrorHandler` deletes a corrupt plain SQLite file, but returns without
deleting when the library has a codec (`hasCodec()`, true for SQLCipher). `EncryptedDatabaseTest`
damages the header and asserts the open fails and the file is left in place, so "never delete files
to recover" holds. A damaged or unopenable database ends on the fail-closed screen with
`DATABASE_UNOPENABLE` (see *Fail closed*); a user-facing restore from `backups/` is later work.
Confirmed on `pft35` (`EncryptedDatabaseTest`): a damaged header through `DatabaseFactory.open()`, and a wrong and
an all-zero key through SQLCipher's `openDatabase` directly, each throw exactly `SQLiteNotADatabaseException`;
`SQLiteDatabaseCorruptException` was not produced on the device.
