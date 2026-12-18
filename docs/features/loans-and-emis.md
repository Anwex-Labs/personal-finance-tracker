# Loans and EMIs

Status: **In progress (plan slice F). Built through F6a (core, database, links, the loan reads, the EMI schedule and its linking by recurring catch-up, and the read-only Loans list).**
The one visible part is the Loans list, reached from More. There is no loan form, no loan detail, no schedule screen and
no way to link an expense by hand yet. Later steps of the plan add them, and this page grows with them.
PRD: LN-1 to LN-3. Plan: [2026-12-14-m1a-slice-f-loans.md](../plans/2026-12-14-m1a-slice-f-loans.md).

A loan is a borrowing repaid in monthly EMIs: a home loan, a car loan, a phone on EMI. The household's aim is to see, for
each loan, how many EMIs are paid, how many are left and how much remains to pay.

## The Loans screen (F6a)

More has a **Loans** row ("EMIs and what is left to pay") that opens the list; Back returns to More. Today the list only
shows loans that already exist; nothing in the app can create one yet, so on a fresh install it shows its empty state.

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

**Not built yet (later steps):** the add button and the loan form (F6b), tapping a row to open a loan's detail (F6c), the
EMI schedule screen, linking an expense to a loan from the transaction detail (F7a and later). Until then the list shows no
add button and its rows are not tappable.

Goldens: `loans-list-light`, `loans-list-closed-dark`, `loans-empty-light`, `loans-list-large-text-light`.

## What a loan holds

A lender (required), an optional name ("Home loan"), an optional four-digit loan-account fragment, the EMI amount, the
date of the loan's first EMI, and, when known, the tenure in months, the principal and the yearly interest rate. A loan
that started before the app records how many EMIs were already paid before tracking.

## Where loans are stored (F2)

The database (schema v9) now has a `loan` table, and three nullable link columns: `loan_id` and `neutralised_by_loan_id` on
a transaction (an EMI of the loan; a purchase converted into it) and `loan_id` on a recurring rule (set for an EMI rule).
Existing data is untouched: every new column is empty on an old row, and search still finds old transactions. An EMI is
a new kind of recurring rule; the recurring screens do not offer it, and editing or deleting an EMI rule outside its loan
is refused ("This is managed from its loan"). **No user-facing behaviour is added yet**: nothing in the app creates a loan,
a link or an EMI rule until the later steps.

## Links (F3a)

An expense can be tied to a loan in two ways: as one of the loan's **EMIs**, or as a purchase that was **converted** into
the loan (a phone bought on a card, then moved to EMI). It cannot be both, and only an expense can be either: an income or
a transfer is refused. A link can be moved to another loan or removed, and a closed loan can still be linked (a last EMI
entered late); a deleted loan cannot. Once an expense is linked it can still be edited (amount, title, items), but it can no
longer be made an income until it is unlinked. **No user-facing behaviour yet**: no screen offers a link until the
transaction detail gains its loan actions.

## Loan reads (F4)

What the Loans screens show, computed on every read and stored nowhere. The list is built (F6a, above); the detail
comes with F6c.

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

What a loan's schedule will do for the user once the screens land. **No screen yet**: the loan form and detail come
with F6 (the schedule is created, changed and ended only through the loan, never from the Recurring screens).

- **A schedule is optional.** Choose the account the EMIs are paid from and whether each EMI is logged automatically or
  waits for your confirmation. Everything else comes from the loan: the name, the EMI amount, the EMI day and the
  number of EMIs left (tenure minus EMIs paid before tracking).
- **It starts at the first EMI not yet paid**, so an old loan does not create years of past EMIs. If that date is more
  than a year ago, you are asked to say how many EMIs were already paid.
- **One schedule per loan.** Editing the loan's name, EMI amount or tenure updates the schedule; EMIs already created
  are never changed.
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
- **Known limit (open decision).** The schedule keeps the day of its first date. A first EMI on the 29th to 31st, when
  the first unpaid EMI falls in a shorter month, moves to that month's last day and stays there (a 31 Oct 2025 first
  EMI with 4 paid starts on 28 Feb 2026 and stays on the 28th).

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
