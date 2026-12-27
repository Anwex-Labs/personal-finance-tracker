# Transactions

Status: **You can add, edit, split, view, verify, delete and search for a transaction, and Home is a dashboard**
(plan slice C, steps C4a to C5b). The Transactions tab shows a month of them, the "+" button adds one, and tapping a row opens its
detail, from which you can edit it, split it into items, mark it verified, read its history or delete it (with
Undo); the search icon in the Transactions tab's header finds a transaction by words in its title, description or an
item's note, in any month; Home shows this month's spend, three shortcuts and your latest five. Filters (C5c) and
sort (C5d) narrow and order the month. PRD: L-1 (every transaction has items), L-5 (transfers are not
income or expense), L-9 (every transaction belongs to one account). Plan:
[2026-11-18-m1a-slice-c-transactions.md](../plans/2026-11-18-m1a-slice-c-transactions.md), amended
2026-11-25.

This page grows with each change. Today it describes the Transactions tab, the add and edit form, the detail and
history, search, and Home.

## The Transactions tab

It is the second tab in the bar at the bottom: **Home, Transactions, Accounts, More**. It lists one month of
your transactions at a time. The **Search** icon at the end of its header opens [Search](#search), and the **More options** icon beside it opens
the [Filters](#filters).

- **The month strip.** A row of months under the title, scrolling sideways. The month you are looking at is
  **underlined and bold**; the year is written under the first month and under every January. It lists every
  month from your first transaction to your latest, and always includes this month. Tap a month to see it.
  You can also **swipe the list sideways** to step to the previous or next month. Going forward past today is
  allowed: the next month is simply empty.
- **The totals banner.** Three lines for the month you are looking at: **Expense** (shown with a minus),
  **Income** (shown with a plus, in green) and **Net**, which is income minus expense. A net below zero is
  shown with a minus and is not red: only a negative account balance or a budget you have gone over is red.
  A transfer between your own accounts is in none of the three. Neither is a **purchase converted to an EMI loan**
  (its EMIs count instead), and Home's hero and each day's net leave it out too; the row itself stays visible in the
  month list, in search and in Recent, and unlinking it puts it back in the totals.
- **The days.** Under the banner, each day that has transactions is a block, newest first: the day is
  written "Today", "Yesterday" or as a date, with that day's net total at the end of its heading, and its
  transactions are listed inside it.
- **A transaction row** shows a tile for its category, the title, the category and the account ("Groceries
  · HDFC"), small tags for any tags it has, and the amount at the end, with a minus for an expense and a plus
  (in green) for income.
  - A transaction split into several items shows a receipt tile and "3 items" instead of one category.
  - A transfer shows a transfer tile and "HDFC → Axis Card", and its amount has no sign.
  - A transaction with no title shows its category's name instead (or "Expense" or "Income" if it has no
    single category).
  - An entry that came in automatically and that you have not confirmed shows a **Needs review** label.
  - A purchase you converted to an EMI shows a **Converted to EMI** label. A row has room for one label: if it also needs
    review, **Needs review** keeps the label and "Converted to EMI" is said at the end of its second line, which then
    wraps to as many lines as it needs. The EMIs themselves (the instalments of a loan) get no label, and a transfer never does.
  - The label shows wherever the row does: this list, Home's recent list, search, a loan's detail and a budget's detail.
    The label follows the conversion, so it stays even if you later delete the loan. A converted purchase is not in the
    month's Expense total or the day totals (it is no longer spending); an EMI is.
- **An empty month** says "No transactions this month" under the banner, with the totals at zero (with a filter on,
  see [Filters](#filters)).
- **Your month is remembered.** If you look at September, go to Accounts and come back, the tab is still on
  September. It reads the month again each time you return, so something you added elsewhere is there.
- **Times follow your phone.** Which day or month a transaction falls on is decided in the time zone your
  phone is set to right now, so a transaction made at 23:30 on the 31st in India is in that month.

### For TalkBack

- The header's Search icon is a button named "Search".
- Each month in the strip is read as its full name and year ("November 2026"), as one choice among the
  months, with the chosen one marked selected.
- Each banner line is read once, with its word first: "Expense, ₹2,050.00", "Income, ₹30,000.00", "Net,
  ₹27,950.00" or "Net, minus ₹300.00". The arrows are decoration.
- Each transaction row is read as one item: the title, the category, the account, the tags, the amount with
  its direction ("Expense, ₹486.00"), "Needs review" if it applies and then "Converted to EMI" if it applies, each said once
  whether it is drawn as the label or at the end of the second line.

### Large text and small screens

- Amounts are never cut off. With large text the amount in a row or a banner line moves under its label.
- The tab bar still gives every tab at least 48dp. When the open tab's name does not fit beside the other
  three (the word "Transactions" at large text on a small phone), the bar shows that tab as its icon only; the
  name is still spoken.

## Adding and editing

Tap the **+** button on the Transactions tab to add a transaction; to change one, tap its row and then **Edit** on
its detail (see "Detail and history" below). Both open the same form, titled "New entry" or "Edit entry". The tab
bar is hidden while it is open, Back leaves without saving, and **Save** (at the bottom) writes it and returns to
where you came from: the tab after an add, the detail after an edit, which then shows the change in its history.

- **Type.** Expense, Income or Transfer. A new form starts as an expense. When you edit, an expense and an
  income can be switched into each other, but a transfer stays a transfer and an expense or income never turns
  into one.
- **Amount.** In rupees, up to two decimals. It must be more than zero and not more than the limit. The sign
  comes from the type, so you never type a minus. You type it on a **keypad** (1 to 9, a decimal point, 0 and
  backspace), not on the phone's keyboard: tap the amount and the keypad opens above **Save**. A key that would
  make the amount wrong does nothing (a third decimal digit, a second point, an amount over the limit); a lone 0
  is replaced by the next digit, and a point on an empty amount starts "0.". Tap another field, or press Back,
  to close the keypad (Back closes it first and leaves the form only the next time). The amounts of a split
  form's items are ordinary fields with the phone's keyboard.
- **Account.** Required: pick it from your active accounts. For a transfer there are two, **From account** and
  **To account**, and they must be different.
- **Date.** Opens a calendar. A new transaction takes the time of day it was opened at, and changing the date
  keeps that time. When you edit, the stored time is kept; the date you see is in your phone's time zone.
- **Title, note and bank reference** are all optional; leave them empty and nothing is stored. A title is
  at most 200 characters, a note 2,000 and a bank reference 64. A transaction with no title shows its category
  in the list.
- **Category and tags** (not for a transfer's category). A category is optional, and only categories of the
  type's kind are offered. Switching expense to income (or back) removes a category of the other kind and says
  "Category cleared: it does not fit the new type". Tags are optional; a transfer can have them too.
- **Budgets** (expenses only, optional). When you have a budget that counts "the transactions I add" (a manual
  budget), an expense form shows **Budgets (optional)**: tap it to choose which of those budgets this expense counts
  in, then **Done**. It offers the active manual budgets whose period contains the expense's date, so an older
  expense can go into last month's period of a monthly budget, and changing the date changes what is offered. A
  budget that counts by category or tag is never offered (it counts on its own). One expense can be in several
  budgets and counts at its whole amount in each. If there is no manual budget to offer (and the expense is in
  none), the field is not shown. A budget the expense is already in stays on the list after it is archived, or when
  you move the date outside its period, marked **Archived** or **Outside its dates, not counted**, so you can see it
  and remove it on purpose; changing the title or any other field never drops it. Switching the expense to
  **Income** hides the field and clears the choice (an income, or a transfer, cannot be in a budget), and it does
  not come back if you switch to Expense again. If a chosen budget was archived or deleted while the form was open,
  Save shows "A budget you chose can no longer take this. Choose again." and saves nothing.
- **A transfer** has no category and no bank reference. Saving writes both sides of it together, and editing it
  changes both sides together.
- **What stays as it was.** A category, tag or account that was archived after you made the transaction stays
  on it when you change something else (for example the title). You can still pick a different one.
- **Mistakes.** Every wrong field shows its own message at once and nothing is saved ("Enter a valid amount",
  "Required", "At most 200 characters", "Choose a different account"). If saving fails for another reason the
  form says "Couldn't save. Try again." and keeps what you typed.
- **One save.** Tapping Save twice quickly saves once.
- **A transaction that is gone.** If the one you tapped was deleted meanwhile, the tab says "That transaction no
  longer exists".
- **Every change is recorded** in the audit history with who made it and on which device; an edit that changes
  nothing records nothing.

### Items: splitting one payment

A single payment can be split into items, each with its own amount, category, tags and note (a shop bill that
was groceries, stationery and utilities). On the form, tap **Split into items** under Tags (not offered for a
transfer, which cannot be split).

- **Splitting.** The form becomes an **Items** section with two items. The first keeps the category, tags and note
  the transaction had, and has no amount yet; the second is empty. The amount at the top stays the whole payment.
- **Remaining.** Under "Add item" a line reads **Remaining ₹500.00** (what is still to place) or **Over by
  ₹100.00** (the items add up to too much). It is never a negative number. If the amount at the top is not
  filled in yet it asks for it first.
- **Save waits.** Save is disabled until the items add up to the amount exactly (Remaining ₹0.00), so a split
  can never lose or invent money. Every item needs an amount above zero.
- **Fill remaining** on an item sets it to what the other items leave; it is greyed out when nothing is left.
- **Add item** adds an empty item, up to **50**; at 50 it is disabled and says "Up to 50 items". **Remove**
  (the bin on each item) takes one away. Removing down to **one** item returns the plain form, keeping that item's
  category, tags and note; the amount is the whole payment again.
- **A mistyped item amount** shows "Enter a valid amount" under that item as you type.
- **Switching Expense and Income** clears an item's category of the other kind, with the same notice as the plain
  form; a split form cannot be switched to a transfer.
- **Opening a split entry** (tap its "3 items" row) shows all its items. An item you leave alone is not rewritten,
  so the history records only the items you changed, and a removed item stays in the history. Items are saved
  together with the transaction in one step: either everything is saved or nothing is.
- **From the detail screen** the form can open already split (the route's `split` flag), which is what the detail's
  "Split into items" action does; a transaction imported from a message can be itemised that way.

### For TalkBack

- Each item is a "Item 2" heading with its own fields named for it ("Item 2 amount", "Item 2 category (optional),
  Dining"), and its remove button is "Remove item 2". "Fill remaining" is read in the order of the item it ends.
- The Remaining / Over by line is announced politely when it changes, without moving focus. Every button is at
  least 48dp.
- Account, category, tags and date are each one button that says its name and its value together ("Account,
  HDFC", "Date, Nov 15, 2026"); an error on one is announced with it. Type is one group of choices.
- The amount is one button that says "Amount, ₹250" (or just "Amount" while empty) and opens the keypad. Each
  keypad key is one button named for what it types: "1" to "9", "0", "Decimal point" and "Backspace".
- The "category cleared" notice and the failure message are announced when they appear, without moving focus.
- Every field is at least 48dp tall.

### Motion

The **+** button grows into the new-transaction form, and a row grows into its detail, as one moving shape;
going back shrinks it again. Editing from the detail simply slides the form in, as any screen does. A day's group fades in and out when entries come or go and the
days below slide into place. Every key of the keypad shrinks slightly while pressed and gives a light tick. With "Remove
animations" turned on in the phone's accessibility settings none of this moves: the screens simply appear.

### What is not here yet

There is no way to remove
a category from a transaction once picked (switch the type, or pick another). The settings sheet for the banner (roadmap R-7) is deferred.

## Detail and history

Tap a row, on the Transactions tab or on Home, to open that transaction. The tab bar is hidden while it is open;
**Back** returns to where you came from.

- **At the top.** The amount, said with its type ("Expense", "Income", "Transfer"; an expense is not coloured,
  an income is green), and, for a transaction that has not been confirmed, the words **Needs review**.
- **The facts.** Account (a transfer shows **From account** and **To account**), the date and time, and, for a
  transaction with one item, its category and tags; then the **Budgets** it is in (names, sorted; shown only for an
  expense that is in at least one, and still named after the budget was archived or deleted); then the note and the
  bank reference if there are any, and the status (**Verified** or **Needs review**). A fact that is not set is not shown. A name you archived is
  still shown; one that cannot be found reads "Unknown", never a code.
- **Items.** Only a transaction with more than one item has an **Items** section: one row per item, "Item 2 ·
  Stationery", with its tags and note under it and its amount at the end. A transaction with one item instead
  offers **Split into items**, which opens the form with its items section (a transfer is never itemised).
- **Loan.** For an expense linked to a loan: "EMI · Home loan" or "Converted to EMI · iPhone EMI", after the Budgets;
  tap it to open the loan. The **More options** menu (top right; the loan items are for expenses only) has **Link to a loan**, **Converted to
  EMI** and **Unlink from loan**, and the pickers offer **New loan from this purchase**; see *Loan actions on a
  transaction* in `loans-and-emis.md`. A deleted loan reads "deleted loan" and is not tappable. An expense that is linked
  or converted cannot be changed to an Income in the edit form. History reads "Linked to loan Home loan", "Unlinked from
  loan", "Converted to EMI · iPhone EMI" or "Conversion undone". If the screen is out of date the loan actions answer
  "Unlink it from its loan first" or "Only an expense can be linked to a loan".
- **Goal.** For a transaction that counts towards a savings goal: the goal's name, after Loan; tap it to open the goal
  (a deleted goal reads "deleted goal" and is not tappable). The **More options** menu has **Add to goal** (expense,
  income or transfer; not a purchase converted to EMI) or **Remove from goal**, listed before the loan actions; see
  *Adding transactions to a goal* in `goals.md`.
- **Mark verified.** Offered only when a transaction has not been confirmed yet (one logged automatically, from a
  later release). Tapping it confirms it; the change is recorded in the history. A transfer cannot be marked here.
- **Added by.** "Added by Akash on Pixel · Entered by hand": who created it, on which phone, and where it came from
  (typed by hand, a bank SMS, a bank email, an import or a recurring rule).
- **History.** Every change, newest first, each with what changed ("Amount ₹200.00 → ₹250.00", "Item 2 ·
  Category Groceries → Stationery", "Item 3 removed"), when, and who did it ("by Akash on Pixel"). It names
  categories, tags, budgets and accounts, including ones you have since deleted; it never shows a code. A change
  to the budgets reads "Budgets Goa trip → Goa trip, Wedding". An edit shows one
  entry for the payment's own fields and one for each item that changed, so a single save can appear as two lines.
  A transfer shows the payment's changes once, and "To account" when its destination changed.
- **Edit** (bottom right) opens the form; saving returns here and the history shows the change.
- **Delete** (bottom left) removes the transaction (both sides of a transfer) at once and returns to the screen you
  came from, which says **Transaction deleted** with **Undo** for about ten seconds. Undo brings it back with its
  items. If you leave the screen, or the time runs out, the delete stands (it is still in the audit trail). If an
  account, category or tag it uses was deleted meanwhile, Undo says so and does nothing.
- **If it is gone.** A transaction that no longer exists (for example deleted from another path) returns you to
  the list with "That transaction no longer exists".

### For TalkBack

- Each fact is one item, read as "Account, HDFC". The section titles (Items, History) are headings.
- Each history entry is one item: the title, when, who, then each change; nothing is read twice.
- Edit and Delete are buttons at least 48dp tall; while one is under way they are dimmed. "Needs review" is
  words, not only a colour. The Undo is announced by its snackbar.
- Delete failing (an unexpected error) says "Couldn't delete. Try again." and leaves the transaction as it was.

### Privacy

Titles, notes, bank references, amounts and ids are never written to the log; a failure logs only the kind of record
and the action ("transaction, delete").

## Filters

The **More options** icon (three dots) beside Search in the Transactions tab's header opens a small menu with
**Filters** and **Sort**. Filters narrow the month you are looking at: the list, the totals
banner and each day's total all follow them.

- **The sheet.** It opens from the bottom. Nothing you choose in it changes the list until you tap **Apply**,
  which applies the filters and closes the sheet; **Clear** empties every choice in the sheet and keeps it open
  (Apply then removes the filters from the list). Closing the sheet any other way (Back, a tap outside, a swipe
  down) throws your choices away.
- **Category.** A row of tiles: **All**, then each of your top-level categories, scrolling sideways. Tap one or
  more; choosing a category includes its subcategories. **All** is selected while no category is chosen, and
  tapping it clears the choice.
- **Amount.** A slider with two handles from ₹0 to the month's largest amount, rounded up to ₹100, with the two
  figures written above it. Amounts are whole rupees. A handle left at its end is no limit on that side, so the
  slider untouched means "any amount".
- **Type, Account, Person.** Type is Expense, Income and Transfer. Account lists your active accounts. Person is
  who recorded the transaction; it shows only when two or more people use the household.
- **Title contains** and **Notes contains.** Every word you type must appear in the title, or in the description or
  an item's note. It works like [Search](#search): words are letters and digits, up to 8 words, at most 256
  characters, and text made only of punctuation matches nothing (never everything). Leave a box empty for no
  filter on it.
- **The chips.** While a filter is on, a row of chips sits under the month strip, one for each choice ("Groceries",
  "Expense", "Amount ₹100.00 to ₹500.00", "Title: swiggy"). Tap a chip to remove just that filter. The **X** at the
  start of the row clears them all.
- **The totals follow the filter.** With a category filter the banner counts only the items in that category: a
  ₹2,000 transaction with ₹1,200 of Groceries adds ₹1,200 to Expense under a Groceries filter, and its day total
  counts ₹1,200 too. The row itself still shows its full ₹2,000.
- **Nothing matches.** The month says "No transactions match these filters" instead of "No transactions this
  month".
- **They stay while you move around.** The filters survive switching to another tab and back, rotating the phone and
  changing the month (the new month is filtered the same way). They are not saved: closing the app clears them.
  If a category, account or person you filtered on is removed meanwhile, that part of the filter is dropped.

### For TalkBack

- The category tiles, and the type, account and person chips, are each one group of checkboxes; a tile or chip
  speaks its name once and says whether it is checked. Section titles are headings.
- The two amount figures are read together as one item, "Amount from ₹100.00 to ₹500.00"; the slider's handles are
  the two controls that change it.
- Each chip in the chips row is one button that says what it does ("Remove filter: Groceries"); the all-clear X is
  "Clear all filters". All are at least 48dp.

### Privacy

The words you type into the filter boxes are never written to the log or shown in an error, and the filter is kept
only in the app's memory and its saved screen state, never in the database or in a navigation route.

## Sort

**Sort** in the same overflow menu opens a sheet from the bottom that sets the order of the month's rows. Nothing
changes until you tap **Apply**, which applies the order and closes the sheet; **Clear** puts the sheet back to
**Date, descending** (newest first, what the tab showed before) and keeps it open; closing it any other way throws
your choice away.

- **Sort by.** One of **Date** (when the payment happened), **Date added** (when you entered it), **Date updated**
  (when it was last changed), **Amount** or **Title** (A to Z, ignoring case; entries without a title come last).
  An itemised transaction is ranked by its total, a transfer by its amount.
- **Direction.** **Ascending** or **Descending** (largest, newest or last-in-the-alphabet first).
- **Day groups.** Only the **Date** sort groups the list under day headings. Any other sort is one flat list with no
  day headings, because a day heading means nothing when the order is by amount, title or when you entered it.
- **Totals.** The banner and the filters are unaffected by sort: only the order of the rows changes.
- **Kept while you use the app.** The sort survives switching tabs and changing month; like the filter it is not
  saved past closing the app.

### For TalkBack

- The five keys are one group of radio buttons; each speaks its name once and says whether it is selected. The
  direction is a two-button control. Section titles are headings.

### Privacy

Sort has no typed text; nothing about it is written to the log. It is kept only in the app's memory and saved screen
state, never in the database or in a navigation route.

## Search

The **Search** icon at the end of the Transactions tab's header opens the search screen. The tab bar is hidden there;
**Back** (the header button or the system Back) returns to the Transactions tab.

- **Typing.** Type in the field; the search runs about a third of a second after you stop typing, so it does not
  run on every key. With nothing typed (or only spaces) the screen shows the field and nothing else: no rows, and no
  message. Clearing the field clears the results at once.
- **What it finds.** Every word you type must appear, each at the start of a word, in the title, the description or
  the note of any item of the transaction (not necessarily next to each other), in any month. "note" finds
  "Notebook" and "notebook for school"; capital letters and Latin accents do not matter. Words are letters and
  digits only: punctuation and search symbols (`"`, `*`, `OR`, `-`) have no special meaning, and a search made only of
  punctuation finds nothing rather than everything. Only the first 8 words (32 characters each) count, and the
  field takes at most 256 characters.
- **Results.** The matching transactions, newest first, under day headings ("Today", "Yesterday" or a date), as the
  same rows the Transactions tab shows. There are **no day totals** (the rows are only the matches, so a day's total
  would mislead). A transfer is one result. Deleted transactions never match.
- **No matches.** "No matches" appears once a search for what you typed has finished and found nothing.
- **A long list.** At most 500 transactions are shown; above them it says "Showing the first 500". Type more words to
  narrow it.
- **Opening a result.** Tap a row to open its detail, exactly as on the Transactions tab. **Back** from the detail
  returns to the search with your words and results as you left them; Back again returns to the Transactions tab.
  Deleting from the detail returns to the search with "Transaction deleted" and **Undo**, which puts it back in the
  results. An edit made from the detail shows in the results when you return.
- **The keyboard.** It opens when the search opens, not again on coming back from a detail. The search key on it
  closes it.

### For TalkBack

- The Search and Back icons are buttons named "Search" and "Back", at least 48dp. The field is named "Search
  transactions". Each result row is one item, read like the Transactions tab's rows ("Notebook, Groceries, HDFC,
  Expense, ₹250.00"). The day headings are headings.
- "No matches" and "Showing the first 500" are plain text under the field.

### Privacy

What you type is never written to the log or shown in an error, and no search text is ever part of a navigation
route. The text is turned into plain words by the ledger module before it reaches the database, and is passed as a
parameter, never joined into a query, so no typed text can change what the query does.

## Recurring transactions

A transaction made from a recurring rule (see [Recurring](recurring.md)) has the source **Recurring**, shown in the
detail's "Added by" line. It is an ordinary transaction in every other way: you can edit it, mark it verified (one
that a rule added by itself starts as **Needs review**) and delete it, with the same history and Undo. Deleting it
does **not** bring it back: the rule remembers that the date was handled and never creates it a second time.

## Home

Home is the first tab. Nothing is drawn until your name, this month's figures and your latest transactions have all
been read, so you never see a greeting with no card, or "No transactions yet" for a moment before your rows arrive.

- **The greeting.** "Good morning", "Good afternoon" or "Good evening" by the time on your phone, over your name.
- **The balance card.** Titled "Household · November" (the month you are in). The big figure is **this month's
  spend**, with "Spent this month" above it, and underneath it **In** (income) and **Out** (spend) as words with
  their amounts, so nothing depends on colour. A transfer between your own accounts is in neither figure. The card
  has no budget bar of its own: once you pin budgets (a budget's **Show on Home**), the card becomes a row you swipe,
  **"This month"** first and then one card per pinned budget, and with none pinned there is just this card (see
  [Budgets](budgets.md#home-the-budget-cards)). Spend is not red: only a negative account balance or a budget you
  have gone over is.
- **Three shortcuts.** **Expense**, **Income** and **Transfer**. Each opens the add form already set to that
  type; saving returns to Home with the card and the list updated, and Back returns without saving. There is no
  Budgets shortcut yet.
- **Recent transactions.** Your latest five entries from any month, newest first, under day headings ("Today",
  "Yesterday" or a date). The headings have **no day totals** (the Transactions tab has them). A transfer is one
  entry. Tap a row to open its detail, exactly as on the Transactions tab. **See all** opens the Transactions tab on
  **this month**, even if you had left it on an earlier one.
- **Nothing recorded yet.** The card shows ₹0.00 and the list says "No transactions yet" with an **Add
  transaction** button, which opens the form as an expense.
- **An itemised entry** (more than one item) shows all its items on its detail, like any other row.
- **Fresh figures.** Home reads again each time you come back to it (from a form, or from another tab), and
  rolls over to the new month and the right greeting by itself.
- **Privacy.** Your name, amounts and transaction titles are shown on screen only; none is written to a log.
