# Goals

Status: **In progress (plan slice G, M1a).** The Goals list is built, and a goal can be created from it. The goal detail
is **not built yet**, so a goal cannot yet be opened, changed, archived or deleted in the app, and no transaction can be
added to one from a screen.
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
- **Tapping a row does nothing** until the detail exists.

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
exists". The edit form cannot be reached yet: its entry point is the goal detail (G5c).

## What counts as saved

The amount saved before tracking, plus the live transactions linked to the goal (a transfer counts once). A purchase
converted to EMI can never count. Unverified transactions count, and are shown as unverified.

## Privacy

The list only reads; the form is the only screen that saves a goal, and each save is audited. Goal names and amounts are
never logged.
