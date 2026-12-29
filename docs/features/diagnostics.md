# Diagnostics

Two things (M1a slice H): the **Diagnostics** screen (PFT-H2c), and the codes shown when the app cannot start
(PFT-H2a). Technical design: [persistence-and-security.md](../architecture/persistence-and-security.md),
"Fail closed".

## The Diagnostics screen

**More**, then **Settings**, then **Diagnostics** (under About). It is for checking that your data is healthy, and for
telling someone what is on the phone without showing them any of it. It only reads: opening it changes nothing.

It reads when you open it and when you tap **Refresh**. It does **not** read again just because you come back to the
app, so the figures are from the last time it read. The rows cannot be tapped.

| Group | Row | What it means |
|---|---|---|
| App | Version, Build | The app's version, such as "0.1.0 (1)", and whether it is a release or a debug build |
| Database | Schema | The data layout this app expects ("app") and the one the database has ("file"). They must match |
| | Encryption | Decided by looking at the start of the database file: "SQLCipher" with its version, "Encrypted" (no version reported), "Not encrypted", or "Unknown" (the file could not be read) |
| | SQLite | The version of the database engine |
| | File size (without log) | The size of the main database file in MB (1 MB is 1,000,000 bytes). The write-ahead log beside it is not counted, so the data can take more space than this |
| | Safety copies | How many copies made before an update are kept, and the newest one's schema |
| Records | Accounts to Devices | How many of each the database holds. Deleted records are not counted, except that deleted transactions have their own row and the audit entries, users and devices count every row |
| Integrity | Breakdown mismatches | Transactions that have no item, or whose items do not add up to their amount. It should be 0 |
| Last recurring check | Time, Added, Waiting, Blocked, Failed, Took | The latest check for due recurring entries **since the app started**: when it ran, what it added, what is waiting for you, what is blocked, how many rules failed and how long it took. It is not remembered after the app's process ends; until a check has run it says "Not run since the app started" |
| Lock | Lock after, Screen lock | Your "Lock after" choice, and whether the phone has a screen lock set up |

If the whole check failed, the group shows the time, "Failed: The check failed" and how long it took, and leaves out
the counts, which would all be zero and mean nothing.

Numbers are written the way the phone's locale writes them.

### Warnings

A value that says something is wrong has a warning symbol before it (a screen reader says "Warning"), bold text and
the warning colour:

- the two schema numbers differ;
- encryption reads "Not encrypted" or "Unknown";
- there is a breakdown mismatch;
- the last recurring check failed, or a rule in it failed;
- the screen lock is not set up.

A blocked recurring date is not a warning: it is waiting for you, and Recurring shows it.

### What it never shows

No names (yours, the phone's, an account's, a payee's, a tag's or a goal's), no amounts, no ids, no file paths, no
dates of transactions and no error text. Only numbers, versions, the time of the app's own last check and fixed words.

### If it cannot read

It says "Couldn't read diagnostics" and keeps **Refresh**. Nothing about the error is shown, kept or logged.

## When the app cannot start

If opening your data fails, the app (and quick add) shows the "Your data can't be opened" screen instead of
crashing: a short explanation, a warning not to clear the app's storage or uninstall it, and a fixed code. It never
shows the underlying error, a file path or anything you typed, and it is like every screen: it cannot be
screenshotted.

| Code | What it means | What to do |
|---|---|---|
| `BACKUP_FAILED` | The app could not make its safety copy before updating your data, so it updated nothing. Your data has not been changed or deleted | Check that the phone has free space, then restart the phone |
| `DATABASE_UNOPENABLE` | The database file looks damaged, or the key does not match it. Nothing has been deleted or replaced | Restart the phone; if it keeps happening, note the code |
| `START_FAILED` | Anything else went wrong while starting, including a full disk at another step. The step may have come after your data was updated to this version. It has not been deleted or replaced | Restart the phone; if it keeps happening, note the code |

Do **not** clear the app's storage or uninstall it: that erases your data for good. There is no retry button: the app
tries to open the database once each time it is started, so closing it from recents may not be enough. Restart the
phone.

The other codes on this screen (the key and identity ones, such as `KEK_MISSING` and `IDENTITY_CORRUPT`) are
described in [data-protection.md](data-protection.md).
