# Goals

Status: **In progress (plan slice G, M1a).** The Goals list is built. The goal form and the goal detail are **not built
yet**, so a goal cannot yet be created, opened, changed, archived or deleted in the app, and no transaction can be added
to one from a screen.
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
- **The empty state** reads "No goals yet" with a line about setting a savings target. There is no add button and
  tapping a row does nothing until the form and detail exist.

A screen reader says each thing once: the name, saved of target and date, the percentage, "Reached", the unverified
amount, and a short name for the bar.

## What counts as saved

The amount saved before tracking, plus the live transactions linked to the goal (a transfer counts once). A purchase
converted to EMI can never count. Unverified transactions count, and are shown as unverified.

## Privacy

The screen only reads. Goal names and amounts are never logged.
