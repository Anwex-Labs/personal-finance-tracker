# Diagnostics

Status: only the launch-failure codes are built (M1a slice H, PFT-H2a). The diagnostics screen and its figures come
with PFT-H2c. Technical design: [persistence-and-security.md](../architecture/persistence-and-security.md),
"Fail closed".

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
