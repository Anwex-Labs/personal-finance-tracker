# Security: the app lock

Status: the lock itself is built (M1a slice H, PFT-H1b), with the "Lock after" choice on the Settings
screen (PFT-H1c) and "quick add", which adds a transaction without unlocking (PFT-H1d). PRD: SEC-2.
Technical design: [persistence-and-security.md](../architecture/persistence-and-security.md), "App lock". How stored
data is encrypted: [data-protection.md](data-protection.md).

## What it does for you

Someone who picks up your unlocked phone cannot open the app without your fingerprint or face (a biometric the phone
rates as strong), or your screen-lock PIN, pattern or password. The app has no password of its own.

The one thing you can do without unlocking is add a new transaction ([quick add](#adding-a-transaction-without-unlocking)).

## When it locks

- Every time the app is started fresh, it is locked. That includes first-run setup on a new install.
- As soon as quick add is opened, whatever "Lock after" says.
- When you come back after the **"Lock after"** time or more away (another app, the home screen, the screen off;
  1 minute unless you change it). A shorter trip stays unlocked. Changing the phone's date or time does not affect this.
- It does not lock while it stays in front of you: there is no idle timeout.
- Rotating the phone does not lock it.

The time is counted from when you leave the app. A switch away and back within about 0.7 s does not count as leaving the app, whatever
the choice.

## Choosing "Lock after"

**More**, then **Settings** (the last row, "App lock and diagnostics"). Under Security, **Lock after** shows the current
choice; tap it and pick **Immediately**, **30 seconds**, **1 minute** (the default), **5 minutes** or **15 minutes**.

- A saved choice applies from your next return to the app; you do not need to restart it.
- Each change is recorded in the app's audit trail, with who made it and on which device. Picking the choice already
  shown records nothing.
- If it cannot be saved, the old choice stays in force and the screen says "Couldn't save. Try again."
- If the stored value is ever not one of the five, the app treats it as Immediately, the strictest.

The About section of the same screen shows the app's version, "0.1.0 (1)", and **Diagnostics**, which opens the
[diagnostics screen](diagnostics.md).

## Unlocking

The lock screen shows "App locked" and the phone's prompt ("Unlock Personal Finance Tracker") appears by itself,
once. If it ends without unlocking, one line says why and an **Unlock** button asks again. A finger that is not
recognised keeps the prompt open. **Add transaction**, below **Unlock**, opens quick add.

| Line on the lock screen | When |
|---|---|
| "Unlock cancelled." | You or the system closed the prompt, or it timed out |
| "Too many attempts. Wait a moment, then try again." | The phone is refusing attempts for now |
| "Unlock isn't available right now. Try again." | The phone could not use a biometric or screen lock just then |
| "That didn't work. Try again." | Anything else |

The lock screen holds no names, amounts or other data. While it shows, the rest of the app is not there for TalkBack
or other accessibility services either.

## Adding a transaction without unlocking

Quick add is there to note a payment straight away. There are two ways in:

- **The app icon:** press and hold it and pick **Add transaction**. The launcher lets you drag that entry to the home
  screen.
- **The lock screen:** **Add transaction**, under **Unlock**. It is there once the phone's prompt has ended (so cancel
  the prompt first), not while the prompt shows and not on a phone with no screen lock.

The phone itself must be unlocked: quick add does not open over the phone's own lock screen.

**What it shows:** the new-transaction form, the same one as in the app, and nothing else. There are no tabs and no way
from it into the rest of the app. Its pickers show **names only**: accounts, categories, tags and budgets. An
account is its name beside its type's icon, with **no** type wording, bank or issuer, masked digits or balance (the
app's own form, after unlocking, still shows the type, issuer and last digits). No balances, past entries or payee
suggestions appear anywhere in it. Anyone holding your unlocked phone can see those names and add an entry.

**Save** writes the transaction like any other (recorded in the audit trail under your name and this phone), shows
"Saved" and closes. You cannot see or change it without unlocking the app. **Back** closes without saving.

**It only ever locks.** Opening quick add locks the app, even if you left it unlocked a moment ago, so the next visit
to the app asks you to unlock. Recurring entries that are due are not added from quick add.

**When there is no form.** One line and **Close**, or the app's own "data unavailable" screen:

| Line | When |
|---|---|
| "Open Personal Finance Tracker and finish setting up first." | First-run setup is not finished |
| "Set a screen lock on this phone to add transactions." | The phone has no screen lock |
| The "data unavailable" screen with its code | The database key cannot be produced, or the stored identity is inconsistent |

If opening the data fails in any other way (for example, the backup taken before an upgrade cannot be made), there is
no screen yet: quick add closes, as the app does. A screen for that comes with PFT-H2a.

**Known edges:**

- A quick add you left without saving or closing may still hold that draft, or that message, when you open it again.
- If you leave just as you tap **Save**, "Saved" may appear only when quick add is next brought forward.
- In split screen, opening quick add locks the app beside it.
- If you have no account yet, add one in the app first: quick add cannot create one.

## A phone with no screen lock cannot open the app

The screen says "Set a screen lock" and offers **Open security settings**. Set a PIN, pattern or password and come
back. If you remove your screen lock while the app is open in split screen, it is noticed at the next return to the
app or the next prompt, not at that instant.

## Where you return

After unlocking you are on the screen you left, and Back walks the same way. Text typed in a form is still there after
a lock or a rotation. If Android closed the app in the background, the app starts locked and returns to the same
screen, but typed text is not guaranteed. Open sheets, menus and dialogs are closed when the app locks.

## Recurring entries

Dates that have fallen due are added only while the app is **open and unlocked**. Nothing is written behind the lock
screen except the one transaction you save in quick add.

## What the lock does not protect

- It is **not encryption**. It controls what the app shows. The data on disk is protected separately
  ([data-protection.md](data-protection.md)), and that protection is not tied to the lock, so that bank messages can be
  logged while the phone is locked (M1b).
- Someone who knows your phone's PIN, or has a biometric enrolled on it, can open the app.
- Screenshots and the recent-apps preview are blank (on every screen, with or without the lock). Quick add does not
  appear in recent apps at all.

## Checked on a device, and not yet checked

Checked on the Android 15 emulator with a PIN (2026-12-27): the prompt appears by itself at first start; the PIN
unlocks; cancelling, or going to the home screen during the prompt, leaves "Unlock cancelled." and **Unlock**; a
return after several minutes is locked; returning after Android has closed the app starts locked on the same screen;
and with no screen lock the app stays closed.

**Not yet checked:** anything on a real phone; a fingerprint or face; "Immediately" on a phone (on the emulator
it locks on every return and the PIN unlocks without looping); no glimpse of the old screen on return; and the keyboard hiding when the app locks.

Quick add (PFT-H1d), checked on the same emulator (2026-12-28): the launcher shortcut shows its icon and opens it
(a screen other apps cannot start); it saves without the PIN and closes back to where it was opened from; opening it
over an app left unlocked locks the app, and unlocking returns to the half-filled screen; from the lock screen, Back
returns without a new prompt; it stays out of recent apps; and with no screen lock it shows no form. **Not yet
checked:** quick add on a real phone.
