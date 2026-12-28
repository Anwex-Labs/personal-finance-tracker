# Security: the app lock

Status: the lock itself is built (M1a slice H, PFT-H1b). The "Lock after" choice is on the Settings
screen (PFT-H1c). **Not built yet:** adding a transaction without unlocking, "quick add" (PFT-H1d). PRD: SEC-2.
Technical design: [persistence-and-security.md](../architecture/persistence-and-security.md), "App lock". How stored
data is encrypted: [data-protection.md](data-protection.md).

## What it does for you

Someone who picks up your unlocked phone cannot open the app without your fingerprint or face (a biometric the phone
rates as strong), or your screen-lock PIN, pattern or password. The app has no password of its own.

## When it locks

- Every time the app is started fresh, it is locked. That includes first-run setup on a new install.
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

The About section of the same screen shows the app's version, "0.1.0 (1)". A Diagnostics row joins it with the
diagnostics screen (PFT-H2c).

## Unlocking

The lock screen shows "App locked" and the phone's prompt ("Unlock Personal Finance Tracker") appears by itself,
once. If it ends without unlocking, one line says why and an **Unlock** button asks again. A finger that is not
recognised keeps the prompt open.

| Line on the lock screen | When |
|---|---|
| "Unlock cancelled." | You or the system closed the prompt, or it timed out |
| "Too many attempts. Wait a moment, then try again." | The phone is refusing attempts for now |
| "Unlock isn't available right now. Try again." | The phone could not use a biometric or screen lock just then |
| "That didn't work. Try again." | Anything else |

The lock screen holds no names, amounts or other data. While it shows, the rest of the app is not there for TalkBack
or other accessibility services either.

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
screen.

## What the lock does not protect

- It is **not encryption**. It controls what the app shows. The data on disk is protected separately
  ([data-protection.md](data-protection.md)), and that protection is not tied to the lock, so that bank messages can be
  logged while the phone is locked (M1b).
- Someone who knows your phone's PIN, or has a biometric enrolled on it, can open the app.
- Screenshots and the recent-apps preview are blank (on every screen, with or without the lock).

## Checked on a device, and not yet checked

Checked on the Android 15 emulator with a PIN (2026-12-27): the prompt appears by itself at first start; the PIN
unlocks; cancelling, or going to the home screen during the prompt, leaves "Unlock cancelled." and **Unlock**; a
return after several minutes is locked; returning after Android has closed the app starts locked on the same screen;
and with no screen lock the app stays closed.

**Not yet checked:** anything on a real phone; a fingerprint or face; "Immediately" on a phone (on the emulator
it locks on every return and the PIN unlocks without looping); no glimpse of the old screen on return; and the keyboard hiding when the app locks.
