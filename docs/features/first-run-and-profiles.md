# First run and profiles

Status: **Built** (plan A5, finished in A5f; default categories added in slice B3b; tab bar and the attribution line on More in Cobalt K7). PRD: L-8 (who is using this device). Plan:
[2026-11-01-m1a-a5-first-run-setup.md](../plans/2026-11-01-m1a-a5-first-run-setup.md).

## What it does for you

- **The first time you open the app it asks two things:** your name, and a name for this phone. The
  phone's name starts as the phone's model (for example "Pixel 8") and you can change it. Your name
  starts empty.
- **Why it asks.** Every entry you add is marked with who added it and from which phone, so a
  shared household ledger always shows whose entry it is. That mark is set once, here.
- **Continue checks both names.** A name cannot be empty or only spaces, and cannot be longer than
  100 characters. If one is wrong, the message appears under that field only ("Required" or
  "At most 100 characters") and nothing is saved. The app never shortens what you typed: if it is
  too long, you shorten it. Spaces around a name are dropped when it is saved.
- **Continue also sets up your categories.** In the same step it creates the starter list of categories
  (31 of them: Food & dining, Transport, Salary and so on, see [categories-and-tags.md](categories-and-tags.md)),
  so the app is ready to use. You can rename, recolour, re-icon, archive or delete them afterwards (except
  Loan EMI, which cannot be archived or deleted).
- **Tapping Continue twice saves once.** While it saves, Continue is greyed out.
- **If saving fails unexpectedly** (for example the phone is out of storage), a red line under the fields says "Couldn't save. Try again." and TalkBack reads it out. Nothing was saved, both names stay exactly as you typed them, and Continue works again. The message goes away when you edit a name or tap Continue again. Trying again is safe: the profile and the starter categories are saved in one step, so it can never end up half-saved or doubled (no profile without categories, no categories without a profile).
- **Then you land on Home.** Home greets you: a round badge with your initials ("AG" for
  "Akash Gupta"), "Good morning" (05:00 to 11:59), "Good afternoon" (12:00 to 16:59) or "Good evening"
  (otherwise) by your phone's clock, and your name. Nothing of this shows until your profile has loaded, so
  you never see a greeting without a name. Below it a line points you to the **Accounts** tab to manage your
  accounts; transactions arrive in the next update. The badge is decoration: TalkBack reads the greeting and
  your name once. A floating bar at the
  bottom of the screen has the tabs **Home**, **Accounts** and **More**.
- **Who is using this phone is on the More tab.** Open **More**: under its title it says who is using this
  phone ("Akash · Pixel 8"). This is how you can see the mark that every later entry will carry. It used to
  be on Home; it moved when the tab bar arrived.
- **Every later launch goes to Home, after you unlock the app.** The [app lock](security-and-app-lock.md) comes first
  on every fresh start, Setup on a new install included, so the phone needs a screen lock.
  You are never asked your name again. Pressing Back (or the
  back gesture) on Home leaves the app: Setup is not behind it, so it can never be reached by going
  back. Back on another tab's main screen (Accounts or More) goes to Home first.
- **The tab bar is not shown on Setup**, nor on forms and on the Categories and Tags lists, so nothing can
  take you away from a half-filled form by accident.
- **There is no way back from Setup**, because nothing is behind it.
- **Your names stay on the phone.** They are stored in the encrypted database, never sent anywhere
  and never written to the app's logs. The log notes only that setup was completed.
- **Each phone has its own profile** until sync arrives (M1c, M2).
- **If the stored profile is inconsistent**, the app does not set up a new one. It shows the "Your
  data can't be opened" screen with the code `IDENTITY_CORRUPT` and changes nothing (see
  [data-protection.md](data-protection.md)).

## Behaviour details

- The profile (one user, one device, and the "this is the current device" setting) and the 31
  starter categories are saved in one step, together with their audit entries (three for the profile, one
  per category, 34 in all). The category entries are marked as made by the system, attributed to you and
  this phone.
- If a profile already exists when Continue is tapped (an unlikely race, for example a second
  start of setup), the screen treats setup as done instead of showing an error, because a profile
  exists either way. What you typed is **not** saved in that case: Home shows the profile that was
  already there, and no categories are created.
- A failed save writes only "setup failed" to the app's log, with no details, no error text and no names.
- Rotating the phone on Setup keeps what you typed. If the app is killed mid-setup, the typed text
  is lost and you type the two short fields again.
- In a debug build only, Home has an extra header button, "Design catalogue", for checking the
  look of the app. Release builds do not contain it.

## Where it lives

`app/.../ui/setup/` (`SetupViewModel`, `SetupScreen`, `SetupRoute`), `app/.../ui/nav/` (`PftNavHost`,
`Routes`, `PftTabBar`, `Tab`: Setup on a fresh install, the tabbed app otherwise), `app/.../ui/home/` (`HomeViewModel`, `HomeScreen`, `GreetingHeader`) and `app/.../ui/more/` (`MoreViewModel`, `MoreScreen`: the attribution line). Validation is core's `Validation.requireName`; saving is core's
`FirstRunService.initialise` (which runs `IdentityService.initialise` and then `CategoryService.seedDefaults`
in one transaction). See `app/README.md`. The test that proves the flow end to end is
`SetupFlowTest`.
