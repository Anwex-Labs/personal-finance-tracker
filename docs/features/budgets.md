# Budgets

Status: **Built (plan slice D complete):** the Budgets tab and its list, the create/edit form, the budget detail with
its past periods and history, Home's budget cards, Home's Budgets quick action and the Budgets field on the
transaction form, with every budget read from the stored transactions. PRD: M1a §4 (budgets), B-3 (unverified spending), B-4
(limit history). Plan: [2026-11-30-m1a-slice-d-budgets.md](../plans/2026-11-30-m1a-slice-d-budgets.md); the
owner-approved look is [2026-12-02-budgets-cobalt-mockup.html](../plans/2026-12-02-budgets-cobalt-mockup.html).

This page describes what a budget is, how the list reads, creating and editing a budget, the detail with its past
periods, and archiving and deleting. Tap a row to open the budget's detail; its menu still has **Edit**, **Archive**
and so on.

## What a budget is

A budget is a **spending limit over a period**, with an **alert level**: the share of the limit at which you are warned.

- **Five kinds of period.** Every week, every month, every year (from a start date you pick, so a 1 April start
  gives Indian financial years), a **fixed range** of dates, or **no end** (one open-ended period from the start
  date, for a trip or a goal that never resets).
- **Two ways to count.** **By category** (automatic): the budget adds up the expenses in the categories and tags it
  covers, or all spending when it covers none. **I'll add them** (manual): the budget adds up only the expenses you
  assigned to it. The choice is made when the budget is created and cannot change.
- **A limit** that is kept with its history: a past period keeps the limit it had.
- **Only expenses count.** Income and transfers never do. A transaction that is deleted drops out; restoring it
  brings it back.
- **Every create, edit, archive, delete and undo is recorded** in the audit trail with who did it and from which
  phone.

## Adding transactions to a manual budget

A manual budget ("I'll add them") counts only the expenses you put in it, and you do that **on the transaction form**,
not on the budget:

1. Add or edit an expense (Transactions tab, **+**, or **Edit** on its detail).
2. Tap **Budgets (optional)** and tick the budgets it belongs to, then **Done**, then **Save**.

- **Which budgets are offered.** Active manual budgets whose period contains the expense's date (a monthly budget
  offers the period that contains the date, so an older expense can go into an earlier month; a no-end budget offers
  every date from its start; a fixed-dates budget only its range). Budgets that count by category or tag are never
  offered, and neither are archived ones, except a budget the expense is already in (see below). If nothing can be
  offered, the field is not shown.
- **One expense, several budgets.** The expense counts at its whole amount in each budget you tick; budgets running
  at the same time do not share it. Only an expense can be added: an income or a transfer never counts in a budget,
  and changing an expense to an income removes it from its budgets.
- **A date outside the period does not count.** You can keep an expense in a budget whose period does not contain
  its date (for example after you change the date); it is marked **Outside its dates, not counted** on the form and
  simply is not in that budget's figures. An archived budget it is in is marked **Archived**. Either can be removed
  with a tap, and neither is dropped by editing something else.
- **The budget's own detail** lists exactly the expenses in it at their whole amounts; with none it says "Add
  transactions to this budget from the transaction form". There is no picker on the budget itself.
- **Deleting a transaction** drops it from the budget's figures; undoing the delete brings it back in. The
  transaction's history shows every change to its budgets by name.

## The Budgets tab

Open it from the **Budgets** tab of the bar (the bar now reads Home, Transactions, Budgets, Accounts, More).
It is a list like Accounts: the title sits mid-header, the first row starts about 38% of the way down the screen and
the header collapses to a bar when you scroll.

- **Rows are in one grouped card**, **overall budgets first** (the ones that count all spending), then by name
  ignoring capital letters.
- **Each row shows**, left to right: a round badge (the category's own icon for a budget over exactly one category,
  a ring symbol for every other budget), the **name**, and at the end **how much was spent** in the period, coloured
  by status (green under the alert level, amber from the alert level up to the limit, red over it). Under the name is
  one line of words, and under that a **meter**.
- **The line of words** reads "of ₹8,000.00 · ₹1,500.00 left · 9 days left". An over budget says "over by
  ₹1,200.00" where it said what is left. A budget with **no end** says "no end" in place of the days, a fixed range
  that has finished says "ended 31 Oct", and a budget whose first period has not started says "starts on 1 Jan" and
  nothing else. The days left count today, so the last day says "1 day left".
- **The meter** fills with what has been spent, up to the limit; a thin **tick** marks the alert level. Spending
  that is not yet verified is drawn as a **hatched** stretch after the solid fill, and the words **"₹3,600.00
  unverified"** appear under the meter, only when there is some.
- **Status is never colour alone.** A budget at or past its alert level (and within its limit) carries an
  **"Alert reached"** pill beside its name (under it when they do not both fit on one line); a budget past its limit carries an **"Over"** pill; a budget below its
  alert level has no pill.
- **TalkBack** reads the row's words, the amount spent ("Budget near its limit, ₹6,500.00") and the meter's own
  summary ("81% used, alert at 80%") once each. The unverified amount is read from its visible words, not twice.
- **Which period?** The period that contains today (or the first one, for a budget that has not started or a range
  that has finished). Figures are read again each time you open the tab or come back to it.
- **No budgets yet?** The screen says "No budgets yet" (never before the first read has finished), with an **Add
  budget** button. With budgets listed, the round **+** at the bottom right ("Add budget" for TalkBack) opens the same
  form.

### Creating and editing a budget

The **+** button opens **New budget**; **Edit** in a row's menu (active or archived) opens **Edit budget**. Both are
one scrolling form with **Save** in the bottom bar and Back at the top. Nothing is saved until every field is valid;
then every wrong field shows its own message at once and nothing is written. The messages are fixed words, never
what you typed.

- **Name**: required, at most 100 characters, and not the name of another budget (capital letters ignored; archived
  budgets keep their name, deleted ones do not). A name that is taken says "Already in use".
- **Limit**: the amount for each period, in rupees (Indian or Western grouping, at most two decimals, more than zero).
  `12.345`, `abc` and `0` say "Enter a valid amount".
- **Period** (new budgets only): tap the field and choose one of five in a sheet: **Every week**, **Every month**
  (the default), **Every year**, **Fixed dates** or **No end**. Weekly, monthly and yearly budgets start a new
  period on their own; **Fixed dates** is one range you pick, and **No end** is one open-ended period from the
  start date.
- **Starts on** (new budgets only, every kind): the date every period is counted from. It opens on the **1st of this
  month** for a monthly budget, **1 January of this year** for a yearly one and **today** for the others, and a
  yearly budget for an Indian financial year is simply started on 1 April. If you change the period before you
  have picked a date, the date follows the new period; **once you have picked a date it is kept**.
- **Ends on** (Fixed dates only): opens a month after the start (inclusive); it must be on or after the start date
  ("Must be on or after the start date"). Switching to any other period drops it.
- **Counts** (new budgets only): **By category** adds up your spending in the categories and tags you choose (or
  all spending); **I'll add them** counts only the transactions you add to the budget yourself when you record
  them. A one-line hint under the switch says which. Choosing "I'll add them" **discards any categories or tags
  you had chosen**: a manual budget has no scope.
- **What it counts** (By category only): **All spending**, or **Choose**, which shows a **Categories** field and a
  **Tags** field. Categories open a sheet where you can pick **top-level categories and sub-categories** together
  (a parent also covers its sub-categories); an archived category the budget already counts is shown, marked
  "Archived", and can be removed, but no other archived category is offered. Choose with nothing chosen says
  "Required" (it would otherwise quietly count everything), and at most 50 categories and tags in total.
- **Alert at**: a whole percent from 1 to 100 (digits 0-9 only; default 80), the share of the limit at which the budget
  shows its "Alert reached" pill. It is stored as basis points. An alert level that was stored as something other than a whole percent is
  kept as it is until you change the number.

**When editing**, the **period, its dates and the counting mode are not shown**: they are fixed once a budget is
created, because changing them would misalign every past limit (to change one, archive the budget and create
another). You can change the name, the limit, the scope (By category budgets) and the alert level. **Changing the
limit takes effect from the period shown today**: earlier periods keep the limit they had, and a Fixed dates or No end
budget (one period) simply gets the new limit. An edit that changes nothing writes nothing.

If the budget was deleted while its form was open (or the link was bad), the form closes and the list says **"That
budget no longer exists"**. If saving fails unexpectedly, "Couldn't save. Try again." appears, what you typed is
kept, and one line naming only the kind of record (never a name or an amount) goes to the local log.

### The budget detail

Tap a budget's row to open it. The screen is one budget in **one period**, with a **Back** arrow and, for an active
budget, a three-dots **More options** button at the top.

- **The header** is on the plain canvas (no tint): the budget's **name**, the **period** under it ("Nov 1 – Nov 30,
  2026", in your phone's date order; a budget with no end reads "Since Dec 1, 2026"), then, low on the screen where
  your thumb is, **how much was spent** as the big figure (green under the alert level, amber from it, red over the
  limit) and under it **"of ₹8,000.00 · ₹1,500.00 left"** (or **"over by ₹1,200.00"**, a plain amount, never a
  negative one; a period that has not started says "starts on Dec 1").
- **The period stepper.** A budget that repeats (every week, month or year) has **‹** and **›** at the end of that
  caption line, and swiping the header sideways does the same. **‹** shows the period before: the old limit shows
  there (a limit you changed this month still reads as it was last month, B-4), with that period's own spending and
  transactions. **›** goes forward again. **› is dimmed on the current period** (you cannot look into the future) and
  **‹ is dimmed on the first period**; they are dimmed, not hidden, and TalkBack says they are disabled. A swipe
  toward a dimmed side does nothing. A **fixed-dates** or **no-end** budget has only one period, so it has **no
  arrows, no swipe, no "Past periods"**.
- **The meter** under the header fills with what was spent, with a tick at the alert level and a hatched stretch for
  spending not yet verified. A budget at or past its alert level carries an **"Alert reached"** or **"Over"** pill
  (status is never colour alone) and, when some spending is not yet verified, **"₹560.00 unverified"** in words
  beside it.
- **Details.** *Period* ("Monthly, from the 1st", "Weekly, from Nov 2, 2026", "Yearly, from Apr 1", "Nov 1 – Dec 31,
  2026", "No end, since Dec 1, 2026"), *Covers* (the categories, then the tags, by name, with "(deleted)" after a
  deleted one that the budget still lists; "All spending"; or "Transactions you add to it" for a budget you fill by
  hand), *Alert at* (a percentage) and *Daily pace*, the most you can spend each remaining day, today included, to
  stay within the limit ("₹166.66 a day"). The daily pace row is **left out** when there is none: a period that is
  not the current one, a budget that is already over, and **always for a no-end budget** (there is no last day to
  spread it over).
- **Past periods** (repeating budgets, when there are earlier periods): up to six periods before the one shown,
  newest first, each with its dates, what was spent, what was left (or "over by"), its meter and pill; tap one to open
  it. They always show the limit that period had.
- **The transactions** ("This period · 3 transactions", or "That period ·" for a past one) are the expenses that
  count, in day groups, newest first. Each is shown at the amount **that counts toward this budget**: an expense split
  into items of which only some match the budget shows that part with **"of ₹2,000.00"** (the whole) in its second line,
  so the amounts add up to the big figure. A manual budget lists exactly the transactions you assigned to it, each at
  its whole amount. Tap a row to open that transaction.
- **A budget with nothing counted** says "No transactions in this period"; a manual one says **"Add transactions to
  this budget from the transaction form"** and has no picker (you assign a transaction to a budget on the
  transaction's own form).
- **Deleting a transaction from here.** Open a transaction, delete it, and you land back on the budget with
  **"Transaction deleted"** and **Undo**: the big figure drops, and Undo brings the transaction back (the figure
  rises again). The Undo offer, like the list's, ends after a few seconds or when you leave the screen.
- **History** (at the bottom, newest first) lists what happened to the budget and who did it, one entry for each
  change, like a transaction's history: **Created** (its name, period, limit, what it covers or "Counts transactions
  you add", and the alert level), **Edited** with a line for each change ("Name Food → Dining", "Covers all spending →
  Groceries, Old, Trip", "Alert at 80% → 90%"), **Archived**, **Unarchived**, **Deleted** and **Restored**. Each entry
  says when and "by Akash on Pixel". A change of the **limit** is its own entry: "Limit ₹8,000.00 → ₹9,000.00 from
  Dec 1" for a budget that repeats (the new limit applies from that period on, and earlier periods keep theirs), and
  with **no "from" day** for a fixed-dates or no-end budget, where the new limit replaces the only limit it ever had.
  Categories and tags are named even if deleted since; anything the history cannot read or name shows as
  **"unknown"**, never a raw code. A change nobody can see (for example one that only touches an internal field) gets
  no entry. TalkBack reads each entry once, as one item.

**Actions.** An **active** budget has **Archive** and **Edit** at the bottom. **Archive** moves the budget to the
list's Archived section and returns you there. An **archived** budget's detail (open it from the Archived section)
offers **Unarchive** only, and no Edit, no Archive and no menu: it is history, kept as it was.

**Show on Home (More options).** Pins the budget to **Home**'s budget cards (see [Home](#home-the-budget-cards)).
**"Show on Home"** adds it at the end of your pins; on a pinned budget the item reads **"Remove
from Home"** and removes only that budget, leaving the others in order. You can pin **up to six**; with six pinned,
"Show on Home" is dimmed and says **"Up to 6 budgets on Home"**. Archiving or deleting a budget takes it off Home at
the same moment; restoring or unarchiving it does **not** put it back (you pin on purpose). Each change is recorded in
the audit trail (the setting `home_budget_ids`) with who made it. An archived budget does not offer the item.

If the budget was deleted or does not exist (a stale link), the detail closes and the list says **"That budget no
longer exists"**. A failed action shows a fixed "Couldn't ... Try again." message (nothing changes) and logs only a
kind and an action, never a name, an amount or an id.

### Archive and delete

Each row has a three-dots button ("Actions for Groceries" for TalkBack) that opens a menu. **Edit** is its first entry.

- **Archive** (on an active budget) moves it to the **Archived (n)** section under the list, collapsed until you tap
  it. Archived budgets keep their name, their history and their figures, so a finished budget is not lost.
- **Unarchive** (on an archived budget) moves it back.
- **Delete** is offered **only on an archived budget**, so a budget is never deleted by one slip from the main list.
  It shows **"Budget deleted"** with **Undo** for a few seconds; Undo brings the budget back (to the Archived
  section, as it was), and letting the message time out, or leaving the screen, makes the delete stand. The delete
  is recorded in the audit trail and can be restored later.
- If an action fails unexpectedly, a fixed "Couldn't ... Try again." message appears and nothing changes; the failure
  is logged as a kind and an action only, never a name or an amount.

## Home: the Budgets quick action

Home's row of quick actions is **Expense** (the filled one), **Income**, **Transfer** and, last, **Budgets**. Tap
**Budgets** to open the Budgets tab (the same as tapping it in the bar). At large text the row wraps onto a second
line rather than cutting a label. TalkBack reads it as one button, "Budgets".

## Home: the budget cards

With nothing pinned, Home looks as it always did: one card, **"This month"** (Household · November, the month's
spend, In and Out), with no dots and nothing to swipe. Once you pin budgets from their details (**Show on Home**),
the card becomes a **row of cards you swipe**: **"This month"** stays first, then one card per pinned budget in the
order you pinned them, with a row of dots under it showing where you are. Home never adds a budget you did not pin,
and a pinned budget that is archived, deleted or otherwise gone just stops showing.

A budget card is the same blue card as "This month", the same height, with:

- the budget's **name and its period** ("Groceries · November"; for a budget with no end, "Goa trip · no end, since
  3 Nov"; for a weekly or custom period, its dates);
- what has been **spent** as the big figure, and under it **"of ₹8,000.00"**;
- the **meter** (a thin bar, with a tick at the alert level and a hatched stretch for spending not yet verified);
- **"₹2,900.00 left · 5 days left"**, or **"over by ₹1,200.00 · 5 days left"** when you are over. A budget with no end
  shows no days. A budget that has not started yet says **"starts on 1 Dec"**.

On the blue card the bar and every word are white, the same as the rest of the card: red and amber cannot be read on
the blue, so **the words say where you stand**, never a colour. **Tap a card** to open that budget's detail; going back
returns to Home.

**TalkBack** reads each budget card as one thing ("Groceries, November: ₹5,100.00 of ₹8,000.00, 63%, ₹2,900.00 left,
5 days left"), says **"Card 2 of 3"** with it, and offers **"Next card"** and **"Previous card"** as actions (only the
ones that lead somewhere), so you can move between the cards without a swipe. The dots are decoration and are not read.
At a large font the cards grow together, so they stay the same height whichever one is tallest.

## Behaviours worth knowing

- **A purchase converted to an EMI loan counts toward no budget.** When you move a purchase (a phone bought on a card)
  onto an EMI loan, the purchase stops counting for every budget, automatic or manual, and drops out of the budget
  detail's list of transactions; the loan's EMIs count as ordinary expenses instead, so the money is counted once.
  Unlinking the purchase from the loan brings it back into the budgets it belongs to.
- **Overspend is a plain amount.** The figure at the end of an over budget is what you spent (₹4,200.00 of
  ₹3,000.00), never a negative number; the "over by" words and the red tone say it is over.
- **A budget with no limit on record** (inconsistent stored data) stops the list and the detail from drawing rather than
  showing a made-up figure.
- **The period is checked.** The detail only ever shows a period that really is one of the budget's own (a start date
  that is not, or is in the future, falls back to the current period), so a stale or tampered link cannot show made-up
  figures.
- **Where the arithmetic lives.** Counting, the alert level, the days and the percentages are decided in the budget
  module (`core/budget`); the screen only maps its answer to words and colours.
