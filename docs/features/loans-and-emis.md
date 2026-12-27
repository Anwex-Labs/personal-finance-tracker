# Loans and EMIs

Status: **Built (plan slice F, M1a).** Core, database (schema v10), links, the loan reads, the EMI schedule and its linking by
recurring catch-up, the Loans list, the loan form, the loan detail and its history, the loan actions on a transaction,
the "Converted to EMI" label on rows, and EMI rules in the Recurring screens.
The visible parts are the Loans list, reached from More, its add button (the loan form) and a loan's detail, which opens
from its row and is where a loan is edited, closed, reopened, deleted and given an EMI schedule. An expense is linked to
a loan, or converted to an EMI, from its own screen (see *Loan actions on a transaction*). There is no Loan field in the
add form and no loan filter in Transactions (roadmap R-17).
PRD: LN-1 to LN-3. Plan: [2026-12-14-m1a-slice-f-loans.md](../plans/2026-12-14-m1a-slice-f-loans.md).

A loan is a borrowing repaid in monthly EMIs: a home loan, a car loan, a phone on EMI. The household's aim is to see, for
each loan, how many EMIs are paid, how many are left and how much remains to pay.

## The Loans screen (F6a)

More has a **Loans** row ("EMIs and what is left to pay") that opens the list; Back returns to More. The add button
creates a loan (the loan form, below); on a fresh install the list shows its empty state. **Tap a row to open the loan's
detail** (below). After a delete on the detail the list shows "Loan deleted" with Undo; opening a loan that no longer
exists shows "That loan no longer exists".

- **Open loans**, sorted by name (the lender when there is no name), ignoring case.
- **Each row** reads the name, then "₹25,000.00 a month · 38 of 240 paid" (amounts always show two decimals), with the
  amount still to pay on the right and "left to pay" under it. When the tenure is known a progress bar sits under the
  row. A loan with no tenure reads "₹25,000.00 a month · 2 paid", with no bar and no amount left (it is unknown).
- **An "All paid" pill** replaces the amount on an open loan whose EMIs are all paid (it stays open until you close it).
- **A collapsed "Closed (n)" section** lists closed loans, each with a "Closed" pill and no amount left.
- **The subtitle** reads "n open" (an "All paid" loan still counts as open), "0 open" when every loan is closed, and
  "None yet" when there are no loans at all.
- **The empty state** reads "No loans yet" with a line saying what to add (a home, car or phone EMI).
- **Screen reader.** A row is read as one: the name, the line, the pill, and "left to pay, ₹51,00,000.00" for the
  figure (the caption replaces the word "Balance"); the bar says only its percentage.

**Linking an expense to a loan** is done from the transaction's own screen (see *Loan actions on a transaction* below).

Goldens: `loans-list-light`, `loans-list-closed-dark`, `loans-empty-light`, `loans-list-large-text-light`.

## The loan form (F6b)

The add button on the Loans list opens **New loan**; the form is also the edit form for an existing loan (**Edit loan**,
reached from the loan detail's Edit). Save is in the bottom bar. Every wrong field shows its own fixed message at once
and keeps what you typed; nothing is rounded or changed for you.

**Fields**, in order:
- **Lender** (required) and **Name (optional)**, to tell two loans from one lender apart.
- **EMI amount**: the monthly instalment, more than zero.
- **First EMI on**: the date of the loan's very first EMI (today by default).
- **Tenure in months (optional)**: 1 to 600.
- **EMIs already paid**: how many were paid before you added the loan, "0" by default; it must be filled in and be less than
  the tenure (0 to 600 when there is no tenure). Hint: "Paid before you added this loan".
- **Amount borrowed (optional)**, more than zero.
- **Interest rate (optional)**: per year, from 0 to 100 with up to two decimals (8.5 and 8.55 are fine, 8.555 and 101 are
  not); 0 is allowed (a no-cost EMI). A rupee sign or a comma is refused.
- **Loan account, last 4 digits (optional)**: exactly four digits.

**EMI schedule** (below the fields):
- **Track upcoming EMIs** is on by default. Turn it off for a loan you only want to record: no schedule is created and the
  account and "When due" choices go away.
- **Pays from** (required while tracking) is the account each EMI is paid from.
- **When due**: **Ask me first** (the default: each EMI waits in Needs you for you to confirm) or **Add automatically**.
- **A preview line** says what saving will do, for example "First EMI to track: Jan 5, 2026" and then "12 past EMIs will
  wait for you" (Ask me first) or "12 past EMIs will be added now" (Add automatically). Dates follow your phone's locale.
  The first EMI to track is the first one not yet paid (First EMI on plus the EMIs already paid). The line is hidden while a
  field it depends on is wrong.
- **An old loan.** If the first EMI not yet paid would be more than a year back, Save is refused with "Set how many EMIs
  were already paid" on **EMIs already paid**: say how many have been paid so the schedule starts near today. Nothing is
  saved until you do.

**Saving a new loan** saves the loan and its schedule together (a refused schedule leaves no loan), then adds the EMIs
already due at once: they appear in Needs you (or as transactions, for "Add automatically") as soon as you are back on the
list. If adding them fails the loan is still saved and the next time you open the app tries again.

**Editing a loan** (Q4: what decides the schedule's dates is fixed):
- **First EMI on** and **EMIs already paid** are shown as read-only facts, with the note "These are fixed once a loan is
  added. To change them, delete it and add it again."
- The **Track upcoming EMIs** switch is shown on and disabled when the loan has a schedule; its **Pays from** and
  **When due** stay editable. The tenure must stay above the EMIs already paid.
- **A loan with no schedule shows no schedule section** and an edit does not add one. Adding a schedule to an existing loan
  is the loan detail's "Set up EMI schedule" (below).

Goldens: `loan-edit-empty-light`, `loan-edit-auto-light`, `loan-edit-schedule-off-light`, `loan-edit-confirm-{light,dark}`,
`loan-edit-confirm-large-text-light`, `loan-edit-edit-light`, `loan-edit-edit-no-schedule-light`,
`loan-edit-errors-{light,dark}` and `loan-edit-errors-large-text-light`.

Screen reader: a read-only fact (label over value) is one item; each field's error is spoken as that field's error.

## The loan detail (F6c)

Tap a loan on the Loans list. The screen shows:

- **Header.** The loan's name (the lender when it has no name), "HDFC Bank ··1234" under it (the lender and the last four
  digits of the loan account; only what the title does not already say), and the EMI as the big figure with "a month"
  under it. Back is at the start; a **More options** menu at the end has **Close loan** (or **Reopen loan** for a closed
  one) and **Delete loan**. The bottom bar has **Edit**.
- **Status in words.** "Closed" for a closed loan, "All paid" for an open loan whose EMIs are all paid.
- **Progress.** A bar (none when the tenure is not set) and a line: "38 of 240 EMIs paid · ₹50,50,000.00 left · last EMI
  Dec 2042", or "2 EMIs paid · Tenure not set" with no tenure. When the loan has EMIs paid before tracking, a second line
  says "Includes 36 EMIs paid before tracking". The figures are always the app's own count of EMIs linked to the loan.
- **Next EMI.** When the loan has a schedule, a row reads "Next EMI Jan 5, 2027". Tapping it opens the same sheet the
  Recurring screens use: **Confirm early** adds the EMI (linked to the loan, so the bar and the list update at once) and
  **Skip** skips it. Overdue EMIs wait in Needs you, not here.
- **Set up EMI schedule.** A loan that is open, has no schedule and still has EMIs to pay shows this row. It opens the loan
  form titled **Schedule EMIs**, with the loan shown as read-only facts: you choose only **Pays from** and **When due**,
  and the preview says what saving will do. **The schedule starts after the EMIs the loan already has**: the EMIs paid
  before tracking plus the EMIs you have already recorded against the loan (counted, not dated: an EMI paid a few days
  early or late does not move the next date), so catch-up never adds an EMI you already entered and the progress never
  passes the tenure. If that first EMI to track is still more than a year back, the form says "The first EMI to track is
  too long ago to schedule." and nothing is saved (the EMIs-paid count is fixed once a loan is added).
- **All paid.** When every EMI is paid the line drops the amount left, the "All paid" chip appears and a **Close loan** row
  is offered. Nothing closes the loan by itself.
- **Facts.** Lender, Principal, Interest rate, First EMI, Tenure and Schedule ("Pays from HDFC Savings · asks you"); a fact
  the loan does not have is left out.
- **EMIs.** The newest 24, newest first, each a row that opens the transaction, and "and 12 earlier" when there are more.
- **Converted purchase.** A purchase converted into this loan is listed apart, under "Converted purchase"; it is not an EMI
  and counts toward no figure.
- **In the lists.** In the month list, Home's recent list, search and budget details, a converted purchase carries a
  **Converted to EMI** label (or says it at the end of its second line when it also needs review). An EMI is an
  ordinary expense row with no label. See [Transactions](transactions.md).
- **Close and Reopen.** Closing stops the schedule; reopening resumes it, the dates in between showing as skipped.
- **Delete** asks nothing: the screen goes back to the list, which shows "Loan deleted" with **Undo**. Undo brings back the
  loan and its schedule (the dates in between are filled in by the next catch-up, never silently). The loan's EMIs stay as
  ordinary expenses.
- **If something fails** (for example a close that cannot be saved) a fixed message says so and nothing changes; the
  buttons are off while an action is under way, so a double tap is one action.
- **Screen reader.** The progress bar and line are read together once; each EMI row is read as one item.
- **History.** Below the EMIs, newest first, each row "by <person> on <device>" with its time:
  - **Created**: a list of what the loan was created with (lender, name, EMI, tenure, principal, rate, first EMI date, loan
    account). "EMIs already paid" appears only when it is not zero; the first EMI date and the EMIs paid before tracking
    are fixed once a loan is added, so they appear only here.
  - **Edited**: one line per change, for example "EMI ₹24,500.00 → ₹25,000.00" or "Tenure 240 → 228 months". A side that
    is not set reads "none" and a value that cannot be read reads "unknown"; raw stored text is never shown.
  - **Closed** and **Reopened** (read from the loan's closed day being set or cleared), **Deleted** and **Restored**.
  - Confirm early and Skip add or skip an EMI but write no loan row, so History does not change. An EMI's link to the loan
    shows in that transaction's own history ("Linked to loan Home loan"), not here.

Editing a loan that has a schedule: the tenure must stay above the EMIs the schedule starts after (the EMIs paid before
tracking, or more when it was added late), and the form says so before you save.

Goldens: `loan-detail-{schedule-light,schedule-dark,schedule-large-text-light,no-schedule-light,closed-light,all-paid-light,no-tenure-light,converted-light}`
and `loan-edit-schedule-{light,dark,too-old-light}`, `loan-detail-history-{light,dark,large-text-light}`.

## Loan actions on a transaction (F7a)

Open an expense and its **More options** menu (top right) offers the loan actions. An income or a transfer has no
such menu.

- **Link to a loan.** Opens a list of your open loans, by name; tap one and the expense becomes one of its EMIs. The
  transaction shows a **Loan** fact, "EMI · Home loan", and the loan's EMIs list gains it. Tapping the fact opens the loan.
- **Converted to EMI.** For a purchase you moved onto an EMI (a phone bought on a card). Pick the loan the same way,
  and the fact reads "Converted to EMI · iPhone EMI". The purchase stops counting in the budgets and spending the EMIs
  now carry.
- **New loan from this purchase** (the last row of the Converted to EMI list, and the only row when you have no open
  loans). Opens the new-loan form already filled in: the lender (the card's issuer, else the account's name), the
  principal (the purchase amount), the first EMI a month after the purchase, and **Pays from** (the purchase's account
  while it is active). You enter the EMI amount and the tenure. Saving creates the loan and converts the purchase together.
- **Unlink from loan.** Offered once linked or converted; it removes the fact and, for a converted purchase, makes the
  purchase count again.
- **A deleted loan.** The fact reads "EMI · deleted loan" (or "Converted to EMI · deleted loan"): plain text, not tappable,
  and Unlink is still offered.
- **The edit form.** An expense that is linked or converted can only stay an Expense in the edit form (Income is not offered).
- **History.** "Linked to loan Home loan", "Unlinked from loan", "Converted to EMI · iPhone EMI", "Conversion undone";
  a loan that cannot be found reads "unknown".
- **If the screen is out of date.** Another action may have changed things since it opened. The screen then says
  "Unlink it from its loan first" or "Only an expense can be linked to a loan", and reads again; a loan that has since
  been deleted is simply no longer offered. If the purchase was linked or turned into an income while the new-loan form
  was open, saving shows the same kind of message on the form and creates nothing.
- **TalkBack.** The menu and each picker row are buttons at least 48dp tall; the Loan fact is read once.

## What a loan holds

A lender (required), an optional name ("Home loan"), an optional four-digit loan-account fragment, the EMI amount, the
date of the loan's first EMI, and, when known, the tenure in months, the principal and the yearly interest rate. A loan
that started before the app records how many EMIs were already paid before tracking.

## Where loans are stored (F2)

Since schema v9 the database has a `loan` table, and three nullable link columns: `loan_id` and `neutralised_by_loan_id` on
a transaction (an EMI of the loan; a purchase converted into it) and `loan_id` on a recurring rule (set for an EMI rule).
Existing data is untouched: every new column is empty on an old row, and search still finds old transactions. An EMI is
a new kind of recurring rule; the rule form does not offer it, and editing or deleting an EMI rule outside its loan
is refused ("This is managed from its loan"). Schema v10 adds `anchor_day` to a recurring rule, set only for an EMI whose
first EMI falls on the 29th to 31st (see the schedule section).

## Links (F3a)

An expense can be tied to a loan in two ways: as one of the loan's **EMIs**, or as a purchase that was **converted** into
the loan (a phone bought on a card, then moved to EMI). It cannot be both, and only an expense can be either: an income or
a transfer is refused. A link can be moved to another loan or removed, and a closed loan can still be linked (a last EMI
entered late); a deleted loan cannot. Once an expense is linked it can still be edited (amount, title, items), but it can no
longer be made an income until it is unlinked. The transaction's screen offers these (F7a, below).

An EMI can also count towards a savings goal. A purchase that counts towards a goal cannot be converted to an EMI until it
is removed from the goal, because a converted purchase no longer counts in any total. A purchase in a goal is not
offered **Converted to EMI**, and the loan form ignores it; if the screen is out of date it answers "Remove it from
its goal first". See `goals.md`.

## Loan reads (F4)

What the Loans screens show, computed on every read and stored nowhere. The list (F6a) and the detail (F6c) are built, above.

- **The list** is split into open and closed loans. Each section is ordered by name (or the lender when there is no
  name), ignoring case, then by id, so equal names keep a stable order. Each row carries the loan's progress.
- **The detail** shows the newest 24 EMIs, newest first, plus the total number of EMIs (the basis for an "and n earlier"
  line). Progress counts **all** live EMIs linked to the loan, not just the 24 shown.
- **The converted purchase** is shown apart from the EMIs and counts toward neither the progress nor the EMI count.
- **Deleted and restored EMIs.** A deleted EMI drops out of the list, the count and the progress; a restored one returns,
  because nothing is stored.
- **Closed and deleted loans.** A closed loan has a detail (and stays in the Closed section). A deleted loan has no detail
  and is in neither section.

## EMI schedule (F5a, F5b)

What a loan's schedule does for the user. It is created, changed and ended only through the loan (the loan form and
detail). The Recurring screens list it and let you confirm, skip, pause and resume its dates (see *EMI rules in the
Recurring screens* below).

- **A schedule is optional.** Choose the account the EMIs are paid from and whether each EMI is logged automatically or
  waits for your confirmation. Everything else comes from the loan: the name, the EMI amount, the EMI day and the
  number of EMIs left (tenure minus EMIs paid before tracking).
- **It starts at the first EMI not yet paid**, so an old loan does not create years of past EMIs. If that date is more
  than a year ago, you are asked to say how many EMIs were already paid. A schedule added later to a loan that already
  has EMIs starts after them, by count (see "Set up EMI schedule" above); if all the loan's EMIs are already paid there is
  nothing left to schedule and it is refused.
- **One schedule per loan.** Editing the loan's name, EMI amount or tenure updates the schedule (a tenure at or below the
  EMIs the schedule starts after is refused and nothing is saved); EMIs already created are never changed.
- **EMIs the schedule logs are linked to the loan (F5b).** An EMI that is logged automatically, or that you confirm in
  Needs you, is linked to its loan in the same step as the expense is written, so it counts toward the loan's progress
  and is never half-done. If the loan was deleted by some route that skips its schedule, an automatic EMI waits in Needs
  you instead, and confirming it is refused with nothing written. A closed loan can still receive an EMI the schedule
  owed up to the day it closed, or one you confirm after closing (a late last EMI). EMIs logged before this step existed
  in a test build were not linked and are not linked later.
- **Closing a loan stops its schedule; reopening resumes it**, and the dates in between show as skipped so nothing
  disappears. A closed loan cannot be given a schedule until it is reopened.
- **Deleting a loan deletes its schedule, and restoring brings both back.** A loan whose EMIs are all paid is not
  closed for you; you choose "Close loan".
- **A first EMI on the 29th to 31st keeps that day.** In a shorter month the EMI falls on the month's last day, then
  returns to the real day (a 31 Oct 2025 first EMI with 4 paid gives 28 Feb, 31 Mar, 30 Apr 2026). A schedule created
  before this change keeps the dates it already had.

## Behaviour

- **Fixed at creation.** The first EMI date and the number of EMIs paid before tracking cannot be edited later: they decide
  the dates of the EMI schedule. To change them, delete the loan and create it again.
- **Closed, not archived.** A loan is closed (with the day it was closed) and can be reopened. Editing a closed loan keeps
  it closed. Delete is reversible (restore brings it back as it was, open or closed).
- **Tenure.** Between 1 and 600 months. Editing the tenure to the EMIs already paid before tracking, or fewer, is refused.
  With no tenure the loan has no EMIs-left, amount-left, last-date or progress figures ("unknown").
- **Rate.** 0% to 100% a year, kept in hundredths of a percent. A rate of 0 is a no-cost EMI.
- **Progress is derived, never stored.** EMIs paid are those before tracking plus the live expenses linked to the loan, so
  a deleted EMI drops out and a restored one returns. The amount left is the EMI times the EMIs left (no amortisation,
  no interest split). The last EMI date counts months from the first EMI date, clamped to a short month (a 31 January
  start ends on 28 or 29 February in that year).
- **An itemised EMI counts its whole amount.** An EMI that was split into items still counts as one EMI of its full amount.
- **Audited.** Create, edit, close, reopen, delete and restore are each recorded in the audit trail; an edit that changes
  nothing records nothing. Deleting a loan does not touch the expenses already linked to it.
- **Refusals.** A bad value is refused with a fixed message that never repeats what was typed.

## Converted purchases in totals (F3b)

A purchase converted to an EMI stays in the transaction list and in search, with a **Converted to EMI** label, but it
leaves spending: the Home and Transactions totals, every budget (and the budget's entry list) and the account balance.
The loan's EMIs count instead, in totals, budgets and balances. **Unlink from loan** makes the purchase count again.
Deleting the loan leaves the purchase out of spending (its Undo restores the loan); only Unlink brings it back.

## EMI rules in the Recurring screens (F8)

A loan's schedule appears in Recurring with an **EMI** badge. Confirm, Skip, Pause and Resume work as for any rule;
**Edit** opens the loan's form; there is no Delete (deleting the loan deletes the rule), and a cancelled EMI rule has no
menu. Details are in [recurring.md](recurring.md#emi-rules).
