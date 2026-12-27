# Recurring

Status: **Complete (plan slice E, E1a to E4f, checked against the app on the emulator at E-final):** the Recurring screen, the "Needs you" list, the confirm sheet,
the create and edit form, a rule's detail with Pause, Resume, Cancel and Delete, its History, and Upcoming on Home.
PRD: R-1 to R-5. Plan:
[2026-12-07-m1a-slice-e-recurring.md](../plans/2026-12-07-m1a-slice-e-recurring.md); the look is in
[2026-12-07-m1a-slice-e-recurring-mockups.html](../plans/2026-12-07-m1a-slice-e-recurring-mockups.html).

A recurring rule is a payment that repeats (rent, a subscription, a salary). Each time a date comes due, the rule
either adds the transaction by itself or waits for you to confirm it. This page describes what you can do with
them today.

## Opening the screen

**More**, then **Recurring** ("Rules and subscriptions"). It is a pushed screen with a Back button; the tab bar is
hidden. The subtitle reads "3 active" (the number of active rules). With no rules the screen says "No recurring
rules yet". The **Add rule** button opens the form (see below).

## What the screen shows

- **Needs you.** Dates waiting for you: rules that ask first, and dates the app could not add by itself. Each row
  has the rule's name, "Due Dec 1" and its amount, and a chip: **Overdue** (a date before today) or **Today**.
  A rule with several waiting dates has one row per date.
- **Active.** Every active rule, with "Every month · next Jan 1 · adds automatically" (or "asks you"), a
  **Subscription** badge for a subscription (or **EMI** for a loan's EMI rule), and its amount. A rule with no date left reads "Every month · no more
  dates". A rule with a date waiting is in both lists.
- **Paused and cancelled (n).** Collapsed; tap to open. Rows read "Paused since Nov 3" or "Cancelled"; an EMI rule says "EMI" in that line, since the chip slot holds
  the status.

Tap any row (under Needs you, Active, or Paused and cancelled) to open that rule's detail.

The amount is shown without a sign decision of its own: an expense reads like an expense row elsewhere, an income
like an income, a transfer with no sign.

## Confirming a date

Tap a row under **Needs you** to open a sheet with the rule's name, the due date, and the **Amount** and **Date**
filled in from the rule. Change either (the date may be any day from 1900 to 2100), then:

- **Confirm** adds the transaction as **Verified** (its detail says "From a recurring rule") and removes the row. An amount you
  type is checked like anywhere else.
- **Skip** records the date as skipped: no transaction, and the row goes away for good.

Both buttons are disabled while the app is working, so a double tap adds one transaction. If it fails, a fixed
"Couldn't add it. Try again." (or "Couldn't skip it. Try again.") appears inside the sheet and what you typed is kept.
If the date was already handled meanwhile (for example from another place), the sheet closes and the list refreshes.

## Adding and editing a rule

**Add rule** opens a form; **Edit rule** on a blocked date's sheet opens the same form for that rule. For an EMI rule
(see *EMI rules* below) **Edit rule** opens its loan's form instead, from the Recurring list, Home and the rule's
detail alike.

- **Kind.** Repeating or Subscription. A subscription is always an expense and its name field reads "Provider".
- **Type.** Expense, Income or Transfer (not shown for a subscription). A transfer has "From account" and "To
  account" and no category.
- **Name, Amount, Account, Category, Tags** as in the transaction form.
- **Every** (1 to 99) and a unit (days, weeks, months, years), and **First due on**.
- **Ends.** Never, On a date, or After a number of times (1 to 1200).
- **When due.** **Ask me first** (the default: each date waits under Needs you) or **Add automatically**.

A line under the form previews the schedule: "Next: Thu, Jan 1", and, when the first date is today or earlier, "3 past
dates will be added now" or "will wait for you". **Saving a new rule checks for dates already due once**, so they
appear straight away (under Needs you, or as transactions). A transaction a rule adds by itself is **unverified** (it
shows "Needs review"; you can verify it later) and counts in budgets that include automatic transactions. If that check fails, the rule
is still saved and the check is retried the next time the app is opened and unlocked, or returned to while unlocked.

**Editing** keeps Kind, Type, Every, the unit and First due as plain read-only facts: they are fixed when the rule
is created, so to change them, cancel the rule and add another. Name, Amount, Account, To account, Category, Tags,
Ends and When due can be changed; the change is saved as one audited edit.

"Every" and the count accept digits only; anything else is refused with a message on the field. A save that fails
shows a fixed "Couldn't save. Try again." and keeps what you typed; it never repeats a name or an amount.

## A rule's detail

Opening a rule shows its name (a subscription's provider), a line under it ("Every month · next Jan 1", "Paused
since Nov 3" or "Stopped since Nov 3") and its amount. Below:

- **Status** in words: an "EMI" chip beside it for a loan's EMI rule, "Subscription" for a subscription, and "Active", "Paused" or "Cancelled". (The "since" date
  is the line under the name; the chip says only the state.)
- **Needs attention** when something the rule uses can no longer be used, for example "Needs attention: account
  archived". Edit the rule to fix it.
- **Facts:** Repeats, First due, Ends, When due, Account (From and To account for a transfer), Category and Tags.
  An archived or deleted account or category is still named here.
- **Dates:** the next date with **Confirm early** and **Skip** (not while the rule is paused or cancelled), then the most recent dates: "Dec 1 · Added" (tap to
  open the transaction it added), "Oct 1 · Waiting" (tap to confirm or skip it), "Nov 1 · Skipped" and "Sep 1 ·
  Added, then deleted" (no tap). **Confirm early** and **Skip** on the next date both open the same sheet as a
  waiting date, where you choose Confirm or Skip.
- **History:** what happened to the rule, newest first (see *A rule's history* below).

The bottom bar has **Edit** and **Pause** (or **Resume** for a paused or cancelled rule). The menu at the top has
**Cancel rule** (not on a cancelled rule) and **Delete rule**. Every button is off while one action is working, so a
double tap does it once.

- **Pause** stops new dates from being added or asked. Dates that fall during the pause are not asked for later.
- **Resume** starts the rule again. The dates that fell inside the pause are recorded as **Skipped**, so they show in
  Dates and nothing is added for them.
- **Cancel** stops the rule for good: it moves under "Paused and cancelled" and reads "Stopped since Nov 3". Resume
  brings it back.
- **Delete** goes back to the list and offers **Undo** there for ten seconds. Undo restores the rule. The dates it
  missed meanwhile are not added silently: they fill in through the next check for due dates (when the app is next
  in front and unlocked), and appear under Needs you or as transactions as the rule says.

Cancel and Delete ask no question first: Resume undoes a cancel and Undo a delete. If an action fails, a fixed
"Couldn't pause it. Try again." (or resume, cancel, delete) appears and nothing changes. If the rule was changed or
deleted from elsewhere, the screen reads again and shows how it really stands.

If the rule no longer exists (it was deleted while you looked at it, or the link is stale), the screen goes back to
the list with a fixed "That rule no longer exists" notice.

A transaction a rule added can be deleted from its own detail; the rule's Dates then read "Added, then deleted"
once the rule is read again. There is no Undo for that on the rule's detail.

## EMI rules

A loan's schedule (see `loans-and-emis.md`) is an EMI rule. It lists in Recurring like any rule, with an **EMI**
badge, and its detail shows an **EMI** chip beside the status. Confirm, Skip, Pause, Resume and Cancel work as for
any rule. Two things differ, because the loan owns the rule:

- **Edit** opens the loan's form, not the rule form. The rule form never offers EMI as a kind.
- There is no **Delete rule**: the rule is deleted only by deleting its loan. A cancelled EMI rule has no menu at
  the top at all (nothing is left in it: no Cancel, no Delete).

## A rule's history

The last section of a rule's detail is **History**: what happened to the rule, newest first, each entry with who
did it, on which device and when.

- **Created:** the name, amount, accounts, category and tags it started with.
- **Edited:** one line per changed field, for example "Amount ₹649.00 → ₹699.00".
- **Paused**, **Cancelled**, **Resumed**, **Deleted** and **Restored**. A resume that skipped the dates which fell
  inside the pause reads "Resumed · 2 dates skipped": those skips fold into the resume when they were written within
  5 seconds of it by the same person on the same device **and** the date lies between the day the rule stopped and
  the day it resumed. A date you skip yourself is never folded in: it keeps its own "Dec 1: skipped" entry, even
  right after a resume.
- **One line per date:** "Dec 1: added automatically", "Nov 1: you confirmed", "Oct 1: skipped" and "Sep 1:
  waiting for you". A date in another year also shows its year ("Dec 1, 2026").

A value that cannot be read reads "unknown", and one that was not set reads "none". A deleted rule keeps its
history, and a deleted account or category is still named. History refreshes after every action on the detail
(Pause, Resume, Cancel, a confirm or skip). It is read-only: nothing can be edited from it.

## "Couldn't add automatically"

A rule that adds by itself cannot do it when something it uses is unusable: the account or destination account is
archived or deleted, or its category or a tag is gone. The date then waits under **Needs you** with "Couldn't add
automatically". Its sheet says why ("the account is archived") without naming anything, and offers **Edit rule**
instead of Confirm (you can still change the amount and date, or **Skip** it), so a date is never added to the wrong place. Fix the rule, and the date can be confirmed.

## Home: Upcoming

Home shows an **Upcoming** section between the quick actions and "Recent transactions", but only when something
needs it: a date waiting for you (including an overdue one) or a date due within the next 7 days. With neither, Home
looks as it did before.

- **Rows.** At most three, the dates waiting for you first (the oldest first, so an overdue one leads), then the
  ones due soon. A row is the same as under **Needs you** (the rule's name, "Due Dec 1", its amount and an
  **Overdue** or **Today** chip), and a date not yet due also reads "in 3 days" ("in 1 day").
- **See all.** The link at the top right opens the Recurring screen, and Back returns to Home. It reads
  **See all (4)** when more dates are waiting or due soon than the three shown.
- **Tap a row** to open the same sheet as on the Recurring screen, over Home: **Confirm**, **Skip**, confirm a date
  early, or **Edit rule** for a date the app could not add by itself (it opens the rule's form). After a
  Confirm or Skip the row goes and, for a Confirm, the transaction appears under Recent. If it fails, the sheet
  says so ("Couldn't add it. Try again.") and keeps what you typed.
- **Staying current.** Home also refreshes when the app, open and unlocked, adds dates by itself, so a date
  just added shows under Recent without leaving the screen.

## Staying current

Due dates are generated when the app is in the foreground and unlocked: after you unlock it, and when you come back
to it while it is still unlocked. Nothing is added behind the [lock screen](security-and-app-lock.md). If that happens while the screen is open, the
screen refreshes by itself; it also refreshes whenever you come back to it. Home does the same.

## For TalkBack

Each row reads its name, its due state and its amount once; a chip is text, not colour alone. Every button is at
least 48dp tall, and on the detail each fact reads "label, value" as one item.

## Privacy

Names, amounts and dates are never logged. A failure is logged as an action and a result only.
