# Goals

Status: **Built (plan slice G, M1a).** A goal can be created, opened, changed, archived and deleted, and a
transaction can be added to it from the transaction's detail.
PRD: G-1, G-2. Plan: [2026-12-22-m1a-slice-g-goals.md](../plans/2026-12-22-m1a-slice-g-goals.md).

A goal is a savings target: a name, an amount to reach, optionally a date to reach it by, and an amount already saved
before tracking began.

## The Goals screen (G5a)

More has a **Goals** row ("Savings targets") that opens the list; Back returns to More.

- **Active goals** come first, sorted by name, ignoring case. A reached goal stays among them.
- **A collapsed "Archived (n)" section** lists archived goals, drawn the same way.
- **Each row** reads the name, then "₹10,000.00 of ₹1,00,000.00 · by Mar 2027" (amounts always show two decimals; no
  date part when the goal has no target date), with the percentage saved at the end of the name's line. At large text
  the percentage moves under that second line.
- **The percentage** is rounded down and never shows more than 100%.
- **A progress bar** sits under the row. It is neutral while you are saving and turns positive once the goal is
  reached. Money from unverified transactions is hatched, with the amount in words under the bar
  ("₹4,000.00 unverified").
- **A "Reached" pill** sits beside the name once the saved amount meets the target.
- **The subtitle** reads "n active", "0 active" when every goal is archived, and "None yet" when there are no goals.
- **The add button** opens the goal form.
- **The empty state** reads "No goals yet" with a line about setting a savings target, and its own add button.
- **Tapping a row**, active or archived, opens the goal's detail.

A screen reader says each thing once: the name, saved of target and date, the percentage, "Reached", the unverified
amount, and a short name for the bar.

## The goal form (G5b)

The list's add button opens **New goal**. Saving returns to the list, which shows the new goal; Back leaves without
saving.

| Field | What it takes |
|---|---|
| Name | Required. |
| Target amount | Required, more than zero. |
| Target date (optional) | "Not set" until picked from a calendar, which opens on this month. A past day is allowed. A clear button removes it. |
| Already saved (optional) | "Money already set aside before you started tracking". Blank means zero. |

- **Validation.** Save checks every field and shows all the errors at once, each under its field: "Required", "Enter a
  valid amount" (unreadable, above the largest amount the app holds, or a target of zero). Editing a field clears its
  error.
- **Duplicate names.** A name that another goal has, archived goals included, is refused under the name field with
  "Already in use".
- **A failed save** keeps what you typed and says "Couldn't save. Try again."
- **Rotation** keeps what you typed. It is not restored if Android ends the app in the background.

**Editing** uses the same form ("Edit goal"), with every field filled in and editable, archived goals included. Saving
without a change writes nothing. A goal that no longer exists closes the form, and the list says "That goal no longer
exists". The form is opened by **Edit** on the goal's detail.

## The goal detail (G5c)

- **Header.** The goal's name (cut to one line if long), "Archived" under it for an archived goal, and the saved
  amount with "of ₹1,00,000.00". The amount turns positive once the goal is reached.
- **Progress.** A bar with unverified money hatched, then one line: percentage saved, amount to go, "by" the target
  date and the amount needed a month. Past the date it says "Target date passed"; a reached goal reads "Reached".
- **Note.** How much was saved before tracking and how much is unverified, each only when non-zero.
- **Contributions.** The newest 24, newest first, each dated ("Dec 5", with the year when it is not this one). A
  transfer is one row. "and n earlier" follows when there are more. A row opens the transaction. With none, it reads
  "Add a transaction to this goal from its detail".
- **Deleting a transaction** from its detail returns here with **Undo**.
- **Archive / Unarchive** (top-right menu) moves the goal between the list's two sections; it keeps its contributions.
- **Delete** (same menu) does not ask first. You return to the list, which says "Goal deleted" with **Undo**; Undo
  brings the goal back with its contributions. If another goal has taken its name, it is not brought back.
- **Edit** is the button at the bottom.
- **Reaching a goal.** The bar of a reached goal fills from empty once each time you open the goal, not again on
  return from a transaction, and not at all when animations are removed. Nothing else celebrates.
- A goal that no longer exists closes the screen, and the list says "That goal no longer exists".

### History (G5d)

The detail ends with **History**: what happened to the goal, newest first, each entry with when it happened and who did
it on which device.

| Entry | What it shows |
|---|---|
| Created | The target amount, the target date if one was set, and the amount already saved if it was not zero. The name is in the header, so it has no line. |
| Edited | A line for each of the name, target, target date and already saved that changed, old to new. A cleared date reads "removed"; an added one reads from "none". |
| Archived, Unarchived | The title only. |
| Deleted, Restored | The title only. A deleted goal has no detail, so these are seen after **Undo**. |

Adding a contribution changes nothing on the goal, so it adds no entry here. Words for it in the transaction's own
history are under *Adding transactions to a goal* below. A value that cannot be read shows as "unknown", never as raw stored text.

## Adding transactions to a goal (G6b)

Open a transaction. **More options** (top right) has:

- **Add to goal**, for any expense, income or transfer that is in no goal and was not converted to an EMI loan. It
  opens a list of the active goals by name, each with "saved of target" and "Reached" when met. Tapping one adds the
  transaction. With no active goal it says "No goals yet" and offers **New goal**, which opens the empty form; after
  saving, choose Add to goal again.
- **Remove from goal**, for a transaction that is in one. It does not ask first.

A transaction is in one goal at a time. A transfer counts once, whichever of its two rows you open. The transaction
then shows a **Goal** fact with the goal's name (archived goals included); tap it to open the goal. A deleted goal
reads "deleted goal", cannot be tapped, and the transaction can still be removed from it.

If you delete the goal from the detail opened this way, you return to the transaction with "Goal deleted" and
**Undo** (until you leave the screen). Undo does nothing if another goal has taken its name. A goal found to be gone
says "That goal no longer exists".

The transaction's history reads "Added to goal Emergency fund" (also when moved from another goal) or "Removed from
goal".

If the screen is out of date, nothing is written and it says "That goal no longer exists", "That goal is archived" or
"Unlink it from its loan first". An unexpected failure says "Couldn't add it to the goal. Try again." or "Couldn't
remove it from the goal. Try again."

A purchase that is in a goal is not offered **Converted to EMI** (remove it from the goal first); it can still be
linked to a loan as an EMI.

Not built: a goal on the add form or on transaction rows, a Home card, adding from the goal's screen, and linking
recurring transactions automatically.

## What counts as saved

The amount saved before tracking, plus the live transactions linked to the goal (a transfer counts once). A purchase
converted to EMI can never count. Unverified transactions count, and are shown as unverified.

## Privacy

Every change to a goal (save, archive, unarchive, delete, Undo) is audited; reading writes nothing. Goal names and amounts are
never logged.
