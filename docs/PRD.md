# Personal Finance Tracker — Product Requirements Document

| | |
|---|---|
| **Status** | Draft v0.4 — decisions committed; build is local |
| **Owner** | akashg.sde@gmail.com |
| **Scope of this version** | Milestone 1 in detail; Milestones 2 and 3 as direction only |
| **Source** | Handwritten milestone notes + Q&A (see [Decisions log](#12-decisions-log)) |

**Legend.** Items marked **[Confirmed]** were decided by the owner. Items marked **[Proposed]** are my recommendation and need confirmation. Nothing marked Proposed should be treated as agreed. Open questions are collected in [section 13](#13-open-questions).

---

## 1. Problem

The owner tracks personal and family expenses in Cashew (Android) and shares a Google account with their spouse for sync. Two problems:

1. **Capturing transactions is slow.** Every transaction is typed by hand.
2. **Month-end reconciliation is laborious.** Matching the app against bank, card and UPI records takes significant effort, and errors are hard to spot.

## 2. Goals and non-goals

### Goals
- Make capturing a transaction near-zero effort by logging it automatically from SMS and email.
- Make reconciliation cheap by storing the bank's own transaction reference on every transaction, so records can be matched and de-duplicated deterministically.
- Match Cashew's everyday functionality (budgets, recurring transactions, subscriptions, loans, goals, category hierarchy) closely enough to replace it.
- Rank **accuracy, integrity, privacy and security** above convenience in every trade-off.
- Let the owner switch from Cashew without losing history, by importing Cashew's export (D-1). **[Confirmed 2026-11-01]**

### Non-goals (for M1)
- Publishing on the Play Store or supporting users beyond the owner's household.
- Server-side components operated by the owner (M2 is explicitly serverless).
- Insights and analytics beyond basic budget progress (M3).
- Bank API / Account Aggregator integrations, receipt OCR. **[Proposed]** (Receipt OCR is out for M1; invoice-to-items is tracked as roadmap R-4.)
- Multi-currency. INR only. **[Confirmed]**
- Person-to-person lending/borrowing as a loan type. **[Confirmed for now: loans means EMI loans owed to banks and card issuers]**

## 3. Users

| User | Description |
|---|---|
| **Owner** | Primary user, Android phone. |
| **Spouse** | Second user, own Android phone. In M1 they share the owner's Google account for sync (as today). In M2 each uses their own email. |

Household scale only: two users, a handful of devices, thousands to low tens of thousands of transactions per year.

## 4. Principles

These drive trade-offs and are testable requirements in section 8.

1. **Accuracy over convenience.** An auto-logged transaction is never silently dropped, merged or altered. Uncertain cases are surfaced to the user.
2. **Integrity.** Money is stored exactly (no floating point). Every change is traceable. Sync can't lose or duplicate transactions.
3. **Privacy.** Financial data and message content stay on the owner's devices by default. No third-party analytics, ads or crash reporters that receive financial data. Parsing is on-device.
4. **Security.** Least privilege on every permission and OAuth scope. Data is protected at rest and in transit, and sync data is encrypted before it leaves the device. **[Proposed]**
5. **Replaceable parts.** The sync transport in M1 (Google Drive) is a stopgap that M2 replaces with P2P, so sync sits behind a clean interface.

## 5. Platform and technology

| Area | Decision | Status |
|---|---|---|
| Platform | Android | **[Confirmed]** |
| Local database | SQLite 3 | **[Confirmed]** |
| Distribution | Sideloaded APK for personal use (Play Store policy restricts SMS permissions) | **[Proposed]** |
| Language/UI | Native Kotlin, Jetpack Compose, Room | **[Proposed]** |
| Encryption at rest | SQLCipher (SQLite-compatible), key in Android Keystore, biometric/PIN app lock | **[Confirmed]** |
| Money representation | Integer minor units (paise), one currency per account | **[Proposed]** |
| IDs | Client-generated, globally unique, time-sortable (UUIDv7/ULID) so devices can create records offline without collisions | **[Proposed]** |

## 6. Milestone overview

| Milestone | Theme | Detail level here |
|---|---|---|
| **M1** | Single-household tracker: core ledger, SMS + email auto-capture, Drive-based sync | Full |
| **M2** | Shared entities, serverless P2P sync, balances/outstanding from email, per-user email | Direction |
| **M3** | Insights (requirements open) | Placeholder |

Cross-cutting improvement phases (observability, security, optimisation, analytics) are tracked in §6.3.

### 6.1 Phasing inside M1 **[Confirmed]**

M1 is large. Delivering it in three increments gives a usable app early and de-risks the hardest parts one at a time.

| Phase | Contents | Exit criterion |
|---|---|---|
| **M1a — Core ledger** | Accounts, categories/sub-categories, tags, transactions, budgets, recurring/subscriptions, loans, goals, local encrypted DB, manual entry, Cashew import (D-1) | Owner can run a full month on the app with manual entry only |
| **M1b — SMS capture** | SMS parsing, review inbox, notifications, transaction-reference matching | Owner's bank/UPI/card SMS log automatically and de-duplicate correctly |
| **M1c — Email capture and sync** | Gmail read-only ingestion, Drive app-data sync across devices | Spouse's phone and owner's phone converge to the same ledger |

### 6.2 Roadmap: tracked items

Items the owner has asked to keep, with where each one lands. A plan that defers something the owner wants records it here, so it is not lost in a plan's open questions.

| ID | Item | Lands in | Status |
|---|---|---|---|
| R-1 | **Existing-user picker on Setup** ("I'm already a household member"), using core's `initialiseForExistingUser`. Today each phone is set up as a new user, because nothing in M1a can bring another user's profile onto a device. | The first slice that can: encrypted restore (D-3) or sync (M1c), whichever lands first | Deferred (A5 plan Q1, 2026-11-01) |
| R-2 | **Cashew import** (D-1): bring the owner's existing Cashew data into the app. | M1a slice I: a format spike first, then the ledger import after C-final, then the other entities as their slices land (M1a plan, Slice I) | Planned; needs its own architect plan |
| R-3 | **Launch-failure screen.** Today an unexpected exception from `container.open()` or `identity.currentIdentity()` in `LaunchViewModel` crashes every launch while the cause persists. It fails closed (nothing is changed) but gives no explanation. The fix is a screen with a fixed code and no exception text, path or content. It joins the existing A4b startup-failure follow-up (a failed pre-migration backup or an unopenable database). | M1a slice H2 (diagnostics), with the A4b startup-failure follow-up | Planned in slice H2a (2026-12-26) |
| R-4 | **Invoice image/PDF → proposed items.** Share an invoice and the app proposes items for the user to confirm; nothing is applied without confirmation, and the file stays on the device. Needs an explicit owner decision on on-device OCR (decision 4 and the M1 non-goal "receipt OCR") and a justified share target. | After roadmap R-5 (statistics), with its own architect plan | Future (decision 35, 2026-11-10) |
| R-5 | **Statistics and graphs** for categories, sub-categories, tags, accounts, budgets, loans, goals and users, over week, month, quarter, year or a custom range. Figures are derived from transactions and their items when shown, never stored. | M3 (insights, §15), before roadmap R-4, with its own architect plan | Future (decision 35, 2026-11-10) |
| R-6 | **Pre-release review (release gate, REL-1).** Research how to check an AI-written Android app for security, privacy, stability and latency issues before each release, then plan it: the method, the tools (static and dependency scans, manual review, on-device tests, performance measurement), the pass criteria, who runs it, and how its result is recorded. | Before the first release to a phone (M1a acceptance), with its own research note and architect plan | Planned; research and plan to come (decision 36, 2026-11-16) |
| R-7 | **Transactions list settings sheet** (Cashew-style): choose the totals banner mode and pin account filters on the Transactions tab. | After slice C's Transactions tab (C5c/C5d), with its own small plan | Deferred (Cobalt plan, 2026-11-25) |
| R-8 | **Insights tab slot.** When Insights arrives, it takes a tab and More moves behind the Home avatar; confirm the move then. | M3 (insights) | Future (Cobalt plan Q4, 2026-11-25) |
| R-9 | **Hide-amounts toggle** (the eye on the balance card): mask money on screen until tapped. | Unscheduled; needs its own plan | Proposed (Cobalt plan Q5, 2026-11-25) |
| R-10 | **Natural-language entry** (Cashew "Intelligence": type "coffee 150 at Blue Tokai" and get a proposed transaction). Conflicts with "parsing is deterministic and on-device" and "nothing leaves the device unencrypted" if it calls a cloud model. Only a deterministic on-device parser (or an on-device model) fits, and the result is a proposal the user confirms, never an auto-logged transaction. Needs an owner decision on the model question first. | Unscheduled; own architect plan, after M1b | Proposed (Cashew features, 2026-12-14) |
| R-11 | **Notification capture** (Cashew "Notification Transactions": add a transaction from another app's system notification, for example UPI apps). Needs a notification-listener permission, which is a new and sensitive Android permission, and would feed the same parser and review inbox as SMS (M1b), as untrusted input. | With or after M1b, its own plan and a security review of the permission | Proposed (Cashew features, 2026-12-14) |
| R-12 | **Broadcast-receiver and link entry** (Cashew "Broadcast Receiver" and "App Links": another app or a tapped link adds a transaction). Both are an exported entry point that any app could call, so each needs a justified exported component, strict input validation and a confirm step (Rule C). | Unscheduled; weigh against R-11 | Proposed (Cashew features, 2026-12-14) |
| R-13 | **Pinned transactions**: pin a transaction and duplicate it to now with one tap from the add menu (for example a daily coffee). | Unscheduled; small, after slice C's add flow | Proposed (Cashew features, 2026-12-14) |
| R-14 | **Spreadsheet mailbox** (Cashew "Transaction Mailbox": periodically import and export transactions through a shared Google Sheet). Needs the Sheets or Drive file scope, which is outside the allowed scopes (`gmail.readonly`, `drive.appdata`), and a sheet is not encrypted. Manual CSV and JSON export (D-2) and the encrypted sync (M1c) already cover the need; keep this only if the owner wants a readable sheet. | Unscheduled; needs an owner decision on scopes | Proposed (Cashew features, 2026-12-14) |
| R-15 | **Feedback entry in More** (a link or share-a-report row, as in Cashew's Experimental Features screen). Must not include financial content or leave the device unasked. | Unscheduled | Proposed (Cashew features, 2026-12-14) |
| R-16 | **Experimental-features screen**: opt-in switches for R-10, R-11 and R-12 with a plain warning, so unfinished capture paths stay off by default. | With the first of R-10..R-12 that is built | Proposed (Cashew features, 2026-12-14) |
| R-17 | **Loan chip and goal field in the add form and the transaction filter** (slices F and G link EMIs, conversions and goal contributions from the transaction detail only; slice F Q6, 2026-12-14; slice G Q3, 2026-12-22). | After slices F and G, if wanted | Deferred (slice F plan Q6, slice G plan Q3) |
| R-18 | **Goal withdrawals**: a transaction that takes money out of a goal and reduces its progress. In slice G every contribution adds; a withdrawal needs its own per-link sign. | Unscheduled; needs its own plan | Deferred (slice G plan Q1, 2026-12-22) |

### 6.3 Improvement phases

Cross-cutting work the owner asked to track (2026-12-25). Each phase is planned later, with its own architect plan; its row then links that plan, and a §6.2 item that moves into a phase is marked "moved to P-n", not deleted. The phases are unscheduled: the placement is a candidate only, and no M1b work starts before M1a is accepted (§16).

| Phase | Scope sketch | Builds on (not duplicated) | Binding constraints | Candidate placement | Status |
|---|---|---|---|---|---|
| **P-1 Observability** | Local structured counters for catch-up runs and migrations, and from M1b/M1c for parser hits and misses and when ingestion and sync last ran. A local crash record with a fixed code and no exception text. The "ingestion last ran" health indicator (§9). Masked export of diagnostics (decision 17). | `SafeLog` and its source scan; the diagnostics screen (M1a slice H2); the launch-failure screen (roadmap R-3) | §9 and SEC-5: nothing is transmitted, and no amounts, payees, message text, account identifiers or tokens. A new log store is a schema change. | After slice H2, growing with M1b and M1c | Future; needs its own plan |
| **P-2 Security hardening** | A written threat model, kept current. Test-enforced manifest checks (no exported component without justification, `allowBackup` off, only the allowed scopes) and `FLAG_SECURE` coverage. A dependency-update cadence beyond the per-PR scan. Fixes a release review raises without blocking the release. Hardening reviews before M1b and M1c. | SEC-1..SEC-6; app lock and release signing (slices H1 and H3); the per-PR dependency scan; the release gate (REL-1, roadmap R-6) | SEC-1..SEC-6 are never weakened. Crypto and key handling need the owner asked first. | After the roadmap R-6 method exists, before M1b's SMS receiver | Future; needs its own plan |
| **P-3 Optimisation** | Measure first: seed 50k transactions, time the screens, and confirm or set the §9 target (~200 ms, proposed). Then fix only what fails: queries and indexes, startup time, APK size, background battery use. | The 50k measurement and APK-size follow-up (slice H3); R8 shrinking and its check | No optimisation without a measurement. An index is a migration. A new benchmark or profiling dependency needs justification. | After the slice H3 measurement, if it misses | Future; needs its own plan |
| **P-4 Analytics** | On-device measurement of the app against §10: share captured automatically, parse accuracy, unresolved duplicates, time to reconcile. | §10 success metrics. Spending statistics and graphs stay roadmap R-5 (M3). | SEC-5: no analytics SDK, nothing leaves the device. Figures are derived when shown, never stored (INT-6). | After M1b, when there is auto-captured data to measure | Future; needs its own plan |

### 6.4 Slice letters and issue codes

Issues, steps and branches are named by code, `PFT-<slice letter><step>` (rule: `CLAUDE.md` §6, *Issue codes*).

| Letter | Slice |
|---|---|
| PFT-A | Foundation, including the design system |
| PFT-B | Accounts, categories and tags |
| PFT-C | Transactions |
| PFT-D | Budgets |
| PFT-E | Recurring and subscriptions |
| PFT-F | Loans and EMIs |
| PFT-G | Goals |
| PFT-H | App lock, diagnostics and release. The plan's "H-pins" step (SQLCipher bump) is PFT-H4 |
| PFT-I | Cashew import (reserved) |
| PFT-K | Cobalt redesign |
| PFT-M | Maintenance: work tied to no slice |

The next new slice takes J, then L, then N (M is taken by maintenance). Roadmap items (`R-n`, §6.2) and improvement phases (`P-n`, §6.3) keep their ids; an issue raised for one still gets a `PFT` code.

---

## 7. Milestone 1 — Functional requirements

### 7.0 Automatic discovery of accounts, cards and loans **[Confirmed]**

The app must **detect bank accounts, credit cards and loans from SMS and email and maintain each one uniquely**, instead of waiting for the user to add them.

| ID | Requirement |
|---|---|
| AD-1 | When a parsed message references an account, card or loan the app doesn't know, it creates the entity automatically with status `discovered` (unconfirmed) and attaches the transaction to it immediately. The user can confirm, rename or correct it later. |
| AD-2 | **Unique identity.** Each entity has an identity key built from issuer + instrument type + masked identifier (e.g. last 4 digits, or a loan account fragment). SMS "A/c XX1234" and an email "account ending 1234" resolve to the **same** entity. Two phones that independently discover the same account converge on the same entity ID (deterministic ID from the identity key) instead of creating duplicates. |
| AD-3 | **Ambiguity is surfaced, not guessed.** If a message could belong to more than one entity (e.g. two cards with the same last 4), it is attached to none until the user picks, and appears in the review inbox. |
| AD-4 | **Credit cards** are discovered from card spend alerts and statements; limit, due date and statement amounts are captured as attributes with their source message. |
| AD-5 | **Loans** are discovered from EMI debits (SMS) and loan emails, and from both channels land on the **same** loan entity. Lender, EMI amount and any principal, tenure and outstanding found are captured. Each EMI expense is linked to the loan (LN-1). |
| AD-6 | Each discovered attribute (name, limit, due date, EMI) records its **provenance** (which message, parser version) and is never overwritten silently by a user-edited value. |
| AD-7 | The user can **merge** two entities that are really one, and **split** one that was wrongly merged. Merge/split re-points transactions and is fully audited. |
| AD-8 | Discovered entities and their attributes sync like any other data (Y-2). |

### 7.1 Core ledger

| ID | Requirement |
|---|---|
| L-1 | A transaction has: amount, date/time, type (expense / income / transfer), account, title, description, and **one or more items**. Each item has an amount, an optional category or sub-category, zero or more tags and an optional note. A plain transaction has one item. **[Confirmed]** (decision 35) |
| L-2 | Categories form a two-level hierarchy (category → sub-category). Users can create, rename, recolour/re-icon, reorder and archive both. Archiving never deletes history. |
| L-3 | Tags are free-form, user-defined, many-to-many with transactions. |
| L-4 | Accounts represent the method/account used (bank account, credit card, cash, wallet/UPI). In M1 an account has a name, type, currency and optional identifiers used for matching (e.g. last 4 digits). Balance tracking from email is M2. |
| L-5 | Transfers between accounts, including credit-card bill payments, are a first-class type and are **not** counted as income or expense. A transfer is two linked legs (out of one account, into another). **[Confirmed]** **EMI payments are the exception: they are expenses** (see LN-1). |
| L-9 | **Single-entry ledger [Confirmed after confirming it supports bank-linked tracking].** Every transaction belongs to exactly one account (bank account, card, loan, cash) via `account_id`, so every transaction is linked to its bank/card and can be tracked per account now and later. A credit card or loan is a liability account; its outstanding is derived from its transactions. |
| L-10 | **Balance observations.** Whenever a message or statement states a balance (SMS "Avl Bal", email statement), store it as an observation: account, amount, as-of time, source. M1 shows the last known balance per account. M2 compares computed balance (opening checkpoint + signed transactions) against observations to flag missing or wrong transactions. This replaces the debits-equal-credits check that double-entry would give. |
| L-6 | A transaction's lifecycle state is visible: `unverified` (auto-logged, not yet reviewed) or `verified` (created manually or confirmed). **[Confirmed]** |
| L-7 | Full-text search and filtering by date range, account, category, tag, amount, state. |
| L-8 | Every transaction records who created it (user profile) and on which device. In M1 both users share one Google account, so the user profile is chosen per device on first run. **[Confirmed]** |
| L-11 | **Itemised transactions.** Any transaction, manual or auto-captured, can be broken into items at creation or later. Item amounts always sum exactly to the transaction amount; a save that breaks this is refused. Itemising never changes the payment facts (amount, account, time, bank reference, source, state). Every item change is audited and attributed, and a removed item is kept as a tombstone. Category and tag budgets, filters and statistics count each item's portion; an overall budget counts the transaction once. **[Confirmed]** (decision 35) |

### 7.2 Budgets

| ID | Requirement |
|---|---|
| B-1 | Create budgets by period (weekly, monthly, custom range) and scope (overall, or one or more categories / sub-categories / tags). |
| B-2 | Show spent / remaining / percentage for the current period; flag when exceeding a threshold. |
| B-3 | Unverified auto-logged transactions **count** towards budgets and are visibly marked as such. **[Confirmed]** |
| B-4 | Budget history is retained per period. |
| B-5 | (Sharing a budget between users is M2.) |

### 7.3 Recurring transactions and subscriptions

| ID | Requirement |
|---|---|
| R-1 | Schedule a repeating transaction (daily / weekly / monthly / yearly / custom interval) with start date and optional end date or count. |
| R-2 | A *subscription* is a recurring expense that additionally tracks provider, billing cycle, next due date and active/paused/cancelled status. |
| R-3 | Upcoming items are listed ahead of time. The user chooses per item: create automatically on the due date, or prompt for confirmation. **[Proposed]** |
| R-4 | When an SMS/email transaction arrives that matches an upcoming recurring item (amount, payee, window), link it to that item instead of creating a duplicate. |
| R-5 | Missed or overdue occurrences are surfaced, never silently skipped. |

### 7.4 Loans and EMIs

**Scope for now [Confirmed]:** EMI loans owed to banks and credit-card companies. Person-to-person lending is out of scope for now.

| ID | Requirement |
|---|---|
| LN-1 | **EMIs are expenses [Confirmed].** Each EMI payment is an expense transaction (default category "Loan EMI"), counted in budgets and spending, and **linked to its loan entity**. It is never a transfer. |
| LN-2 | A loan is one entity in the app, whether it is first seen in an SMS or in an email. It holds lender, loan account fragment, EMI amount, start date, and (when found) principal, interest rate, tenure and outstanding. Identity resolution follows AD-2 (lender + loan account fragment), so the SMS EMI debit and the email loan notice update the **same** loan. |
| LN-3 | Paid amount and outstanding are derived from linked EMI transactions. Outstanding amounts stated in emails or statements are stored as balance observations (L-10) on the loan. |
| LN-4 | The EMI schedule feeds the recurring engine (R-1), so upcoming EMIs appear ahead of time. An incoming EMI debit is matched to the schedule and linked, not double-counted (R-4, X-3). |
| LN-5 | Credit-card EMI conversions are loans against the card issuer and follow the same rules. When a card purchase is converted to EMI, the instalments are logged as the expense and the original purchase is neutralised by linking it to the loan (audited), so nothing is counted twice. **[Confirmed]** |

### 7.5 Goals

| ID | Requirement |
|---|---|
| G-1 | A goal has a name, target amount, optional target date, and progress derived from linked contributions. |
| G-2 | Transactions can be linked to a goal as contributions. |
| G-3 | (Splitting a transaction across shared goals/budgets is M2.) |

### 7.6 Automatic capture — SMS

| ID | Requirement |
|---|---|
| S-1 | With the user's permission, read incoming SMS and parse transaction messages from configured senders (banks, cards, UPI apps). |
| S-2 | Parsing uses **deterministic, on-device templates only**. No message content leaves the device. **[Confirmed]** |
| S-3 | A parsed message creates a transaction in `unverified` state with extracted amount, direction, date, account (by last-4 / sender), payee/merchant, and bank reference. |
| S-4 | Messages that look financial but can't be parsed go to an "unparsed" queue for manual action — never ignored. |
| S-5 | Each new auto-logged transaction triggers a notification prompting the user to check category/tags/title. Notifications are batchable and don't expose full amounts on the lock screen unless the user opts in. **[Proposed]** |
| S-6 | Auto-categorisation is rule-based and learnt from the user's past choices (e.g. merchant → category). It only proposes; the user confirms. **[Proposed]** |
| S-7 | Parsers are data-driven (one template per sender/format) so new formats can be added without a rewrite, and each template has unit tests built from redacted real messages. |
| S-8 | Reading existing historical SMS (backfill) is user-initiated and idempotent. |
| S-9 | OTP and other non-financial messages are never stored. |
| S-10 | **Read-only.** The app only reads SMS and email. It never deletes, edits, sends or marks them. **[Confirmed]** |
| S-11 | **Parse log.** When a message can't be parsed, or the user flags a transaction as wrongly parsed ("Report parse error"), the app keeps an entry with the source message text and parser version, in the encrypted local DB, never synced. Messages that parse successfully are not stored: only the message ID and parsed fields are kept, and they can be re-read from the phone or mailbox if re-parsing is needed. **[Confirmed, including encrypted-local-only storage; extraction of this log is a later feature. Tooling to share redacted samples: `tools/redact`]** |
| S-12 | **Messages are untrusted input.** Sender headers can be spoofed and scam messages mimic bank alerts. Reject messages containing links or phishing wording, require a plausible sender header, and rely on the `unverified` flag so a forged alert is never treated as fact. **[Proposed]** |
| S-13 | Sender matching strips the operator prefix (e.g. `VM-`, `AD-`) and suffix (e.g. `-S`) and matches the remaining header against an alias registry per bank. See `docs/research/indian-bank-sms.md`. |

### 7.7 Automatic capture — Email

| ID | Requirement |
|---|---|
| E-0 | **Two Google identities per device [Confirmed].** The shared account (sync/backup, Drive only) and the user's **personal** account (Gmail read-only). A person's email is read **only on their own device**; the resulting transactions reach the other person through sync. The shared mailbox is never read for transactions. |
| E-1 | Read transaction alerts/statements from Gmail using the **read-only Gmail API scope** (`gmail.readonly`) via OAuth. No send/modify/delete scope. **[Confirmed]** |
| E-2 | Only messages from configured senders / matching configured filters are fetched and parsed; the app does not index the whole mailbox. **[Proposed]** |
| E-3 | Parsing is on-device and deterministic (same rules as S-2), producing `unverified` transactions with the same notification flow. |
| E-4 | OAuth refresh tokens are stored in the Android Keystore-backed encrypted storage. Revoking access in the Google account stops ingestion with a clear in-app error. |
| E-5 | **Known risk:** an OAuth client for a sensitive/restricted scope that isn't Google-verified shows a warning screen and may have limits (including token lifetime depending on publishing status). This must be validated early — see section 11. |

### 7.8 Transaction reference and reconciliation

The note: *"link txn ref into data for better reconciliation."*

| ID | Requirement |
|---|---|
| X-1 | Every transaction stores its **source** (manual / SMS / email / import / recurring) and, where available, the **bank reference** (e.g. UPI reference/UTR/RRN, card authorisation code, NEFT/IMPS ref), the **originating message ID**, and an identifying account fragment. |
| X-2 | **Idempotent ingestion:** a given source message always maps to the same transaction (deterministic ID derived from source + message ID). Re-scanning SMS/email, or two devices reading the same mailbox, must not create duplicates. |
| X-3 | **Cross-source de-duplication:** the same real-world payment often arrives as an SMS *and* an email *and* possibly a manual entry. Matching on bank reference is exact. Absent a reference, fuzzy match (same account, same amount, close timestamp, similar payee) produces a **"possible duplicate"** suggestion. |
| X-4 | The app never auto-deletes or auto-merges on a fuzzy match. Exact-reference matches may auto-link the two sources to one transaction while retaining both source records. **[Proposed]** |
| X-5 | A transaction shows all its linked source records so the user can see *why* it exists. |
| X-6 | Month-end reconciliation view: list of `unverified` transactions, possible duplicates, unparsed messages, and transactions with no matching source evidence. Goal: reconciling a month means clearing one short list, not re-comparing everything. **[Proposed]** |

### 7.9 Sync (M1: through Google)

The note: *"Sync across devices through gmail."* Interpreted as Google-account-based sync via the **Drive app-data folder**. **[Confirmed]**

| ID | Requirement |
|---|---|
| Y-1 | Devices sync through a hidden app-data folder in Google Drive using the non-sensitive `drive.appdata` scope, signed in with the **shared household Google account**, which is used only for sync and backup. **[Confirmed]** |
| Y-2 | Sync is **operation-log based**: each device appends immutable change records (create/update/delete-as-tombstone) with a device ID and a hybrid logical timestamp. Devices merge logs deterministically. **[Proposed]** |
| Y-3 | Sync payloads are **encrypted client-side** before upload, using a key that never leaves the user's devices. Google can't read the ledger. **[Confirmed]** The key is derived from a **passphrase entered on each device** (Argon2id), so it is recoverable and never stored in Google. **[Confirmed]** |
| Y-4 | **Raw SMS/email text is never synced**; only parsed transaction data and the source references needed for de-duplication (X-2). **[Proposed]** |
| Y-5 | Conflicts on the same field are resolved deterministically and visibly (e.g. last-writer-wins by logical clock, with the losing value retained in history). No silent data loss. |
| Y-6 | Sync works offline-first: the app is fully usable without a network and converges when connectivity returns. |
| Y-7 | The sync layer sits behind an interface so M2 can swap Drive for P2P without changing the data model. |
| Y-8 | A manual "verify ledger" check (e.g. a hash/count comparison across devices) shows whether devices agree. **[Proposed]** |

### 7.10 Data portability

| ID | Requirement |
|---|---|
| D-1 | Import the owner's existing data from **Cashew's export**, so switching keeps history. **Un-deferred 2026-11-01 (decision 32; roadmap R-2).** Accounts, categories and sub-categories, tags and transactions (including transfers) come first; budgets, recurring/subscriptions, loans and goals follow as those entities land. Rules: the export file is untrusted input and is only read, never changed; money converts to exact paise, and an amount that does not convert exactly is flagged for review, never rounded; every imported record has source `import` (X-1) and an audit entry; importing the same file again creates no duplicates (Cashew's own IDs are kept as the external reference); a preview shows counts before anything is written, and anything that cannot be mapped is listed for review, never silently dropped; the file never leaves the device, and real exports are never committed (redacted fixtures only). A spike on a real export confirms the format (CSV and/or Cashew's backup database) before any code. |
| D-2 | Full export to open formats (CSV and JSON), including the audit trail. |
| D-3 | Encrypted local backup and restore. |

---

## 8. Security, privacy and integrity requirements

| ID | Requirement | Status |
|---|---|---|
| SEC-1 | Database encrypted at rest (SQLCipher), key held in Android Keystore. | Confirmed |
| SEC-2 | App lock with biometric / device credential; auto-lock after a configurable timeout; screen content hidden in recents. One exception (decision 40): a transaction can be added without unlocking the app. | Confirmed |
| SEC-3 | Permissions requested only when needed (SMS at first enable, notifications, network). No contacts, location, or storage-wide access. | Proposed |
| SEC-4 | OAuth scopes limited to `gmail.readonly` and `drive.appdata`. | Confirmed |
| SEC-5 | No analytics/crash SDKs that transmit financial content. Logs never contain amounts, payees, message text or tokens. | Proposed |
| SEC-6 | Local backups and sync data are encrypted; Android auto-backup of app data is disabled unless encrypted. | Proposed |
| INT-1 | Amounts stored as integers in minor units. No floating point in money math. | Proposed |
| INT-2 | Every create/edit/delete is recorded in an audit trail (what changed, when, by which device/user, from which source). Normal edits are allowed; the audit trail makes them traceable. | Confirmed |
| INT-3 | Deletion is a soft delete (tombstone) that syncs and is recoverable. | Proposed |
| INT-4 | Database changes are transactional; a crash mid-write can't leave partial transactions. | Proposed |
| INT-5 | Migrations are versioned and tested, with an automatic pre-migration backup. | Proposed |
| INT-6 | Derived totals (balances, budget spent, goal progress) are computed from transactions and can always be re-derived. No hand-maintained running totals that can drift. | Proposed |

### 8.1 Release gate **[Confirmed]**

The app is written largely by AI coding agents ("vibe coded"). Automated tests and the per-PR reviews catch a great deal, but they are not enough assurance for an app that holds a household's financial data. So every release passes a dedicated review first.

| ID | Requirement | Status |
|---|---|---|
| REL-1 | **No release without a pre-release review for security, privacy, stability and latency.** A release is any build installed on the owner's or the spouse's phone (the sideloaded, release-signed builds of decision 31), including every milestone acceptance build. Debug builds on the emulator are not releases. The review covers: **security** (attack surface, permissions, manifest, secrets, dependencies, untrusted SMS and email input); **privacy** (nothing leaves the device unencrypted, and no financial content in logs, crash output or anything shared); **stability** (crashes, data integrity, migrations and the upgrade path from the previous release); and **latency** (the responsiveness target in §9). Every finding is fixed before release, or the owner explicitly accepts it in writing. The result is recorded with the release. It is a must-do: no deadline or size of change skips it. The method, tools, pass criteria and record format are still to be researched and planned (roadmap R-6). | Confirmed |

## 9. Non-functional requirements

- **Offline-first.** All core features work without network.
- **Responsiveness.** Common screens (add transaction, list, budget view) respond in under ~200 ms on a mid-range device at 50k transactions. **[Proposed]**
- **Reliability of capture.** SMS ingestion must survive process death, reboot and battery optimisation (broadcast receiver plus WorkManager). Email polling runs on a schedule suited to the platform's background limits.
- **Testability.** Parsers, matching/de-dup, recurring engine, budget math and sync merge are pure, heavily unit-tested logic.
- **Observability without leakage.** Local-only diagnostics screen (parser hit/miss counts, last sync, last email fetch), no financial content.

## 10. Success metrics (personal)

| Metric | Target |
|---|---|
| Transactions captured automatically (SMS + email) vs. typed manually | ≥ 80% **[Proposed]** |
| Auto-parsed transactions with correct amount/direction/account | ≥ 99% on the template set; the remainder land in the unparsed queue, not in the ledger wrongly |
| Duplicate transactions in the ledger after a month | 0 unresolved |
| Time to reconcile a month | Under ~15 minutes **[Proposed — owner to set the target]** |
| Devices in agreement after sync | 100%, verified by the ledger check (Y-8) |

## 11. Risks and dependencies

| Risk | Impact | Mitigation |
|---|---|---|
| **Gmail OAuth for an unverified personal app** (warning screen; limits on token lifetime and users depending on publishing status) | Email ingestion could stop periodically | Validate in a spike *before* committing to M1c; document the exact setup; fall back to re-auth UX; revisit IMAP only if unavoidable |
| **SMS permissions and Play Store policy** | App can't be distributed through Play | Sideload only (decision above) |
| **Android background limits / OEM battery killers** | Missed SMS or email | Receiver + WorkManager, in-app health indicator, "ingestion last ran" display, user guidance |
| **Parser brittleness** (banks change formats) | Missed or wrong transactions | Data-driven templates, tests from real samples, unparsed queue, parser-version recorded on each transaction |
| **Shared Google account in M1** | Both phones may read the same mailbox and double-log | Idempotent ingestion (X-2) |
| **Sync conflicts / corruption** | Divergent ledgers | Op-log design, deterministic merge, ledger check, encrypted backups |
| **Scope size of M1** | Slow time to first value | Phase M1a/b/c (6.1) |
| **Lost/stolen phone** | Exposure of financial data | Encryption at rest, app lock, ability to revoke Google access |

## 12. Decisions log

| # | Decision | Date |
|---|---|---|
| 1 | Android app; local SQLite 3 as the database | from notes |
| 2 | M1 sync uses the **Google Drive app-data folder** (not Gmail as transport) | 2026-10-04 |
| 3 | Email is read with the **Gmail API, `gmail.readonly` OAuth** | 2026-10-04 |
| 4 | SMS/email parsing is **deterministic templates only, on-device** — no cloud LLM, no on-device model | 2026-10-04 |
| 5 | Auto-logged transactions are **counted immediately and flagged `unverified`** until reviewed | 2026-10-04 |
| 7 | Loans = EMI loans owed to banks and card issuers, for now | 2026-10-04 |
| 8 | INR only | 2026-10-04 |
| 9 | Normal edits with full audit trail (not append-only) | 2026-10-04 |
| 10 | Cashew import deferred *(superseded by 32)* | 2026-10-04 |
| 11 | App is read-only on SMS/email; failed or wrong parses go to a local log; extracting the log is a later feature | 2026-10-04 |
| 12 | Per-user attribution (created by user and device) in M1 | 2026-10-04 |
| 13 | SQLCipher, app lock, client-side-encrypted sync, and the M1a/b/c phasing are approved | 2026-10-04 |
| 14 | Build effort must stay within the owner's Claude token limit (see section 16) | 2026-10-04 |
| 15 | App must auto-detect accounts, cards and loans from SMS/email and keep them unique (§7.0) | 2026-10-04 |
| 16 | Single-entry ledger with per-account linking, first-class transfers and balance observations | 2026-10-04 |
| 17 | Parse log is encrypted and local-only; masking when exported is a later feature | 2026-10-04 |
| 18 | Shared Google account is for Drive sync/backup only; email is read on each person's own device from their personal mailbox | 2026-10-04 |
| 19 | Sync key is passphrase-derived | 2026-10-04 |
| 20 | Budget: Claude Pro plan + $100 free cloud credit | 2026-10-04 |
| 21 | Engineering rules (graphify, no secrets in repo, starter kit, security review before PR) are in `docs/TECHNICAL.md` | 2026-10-04 |
| 22 | **Building locally** on the owner's machine with their Claude Pro plan; cloud credit is not relevant | 2026-10-04 |
| 23 | Agent models: **architect = Opus (high)**; **developer, including parser work = Sonnet (high)**; code-reviewer = Sonnet (high) *(reviewer not specified by the owner; set to match the developer, to confirm)* | 2026-10-04 |
| 24 | Scope of the current step: commit decisions, docs and setup only; no application code | 2026-10-04 |
| 25 | Transfers and credit-card bill payments are not income/expense; **EMIs are expenses** linked to their loan entity | 2026-10-04 |
| 26 | Loans/EMIs found via SMS or email resolve to one loan entity | 2026-10-04 |
| 27 | Card purchase converted to EMI: instalments are the expense; the original purchase is neutralised by linking it to the loan | 2026-10-04 |
| 28 | The blank fifth item in the technical rules list was a mistake; there are four rules | 2026-10-04 |
| 29 | Toolchain pinned about two years old (late 2024) for better support: AGP 8.7.3, Gradle 8.10.2, Kotlin 2.1.0, Compose BOM 2024.10.01, JDK Temurin 17 (latest patch); **minSdk 33 (Android 13)**, target/compileSdk 35; minimal SDK packages only. Details in `docs/TECHNICAL.md` §7.1 | 2026-10-28 |
| 30 | Database libraries: **Room 2.7.1** and **SQLCipher (`sqlcipher-android`) 4.7.2**, the newer options, chosen over the older 2.6.1 / 4.6.1 *(version superseded by 41)* | 2026-10-28 |
| 31 | **No USB debugging on the primary phone** (it runs payment apps). Development and testing use the emulator, with fake SMS via `adb emu sms send`; the phone gets only sideloaded, release-signed builds | 2026-10-28 |
| 32 | Cashew import **un-deferred**: it lands in M1a as slice I, a format spike on the owner's real export first, then the ledger import after C-final (D-1, roadmap R-2) | 2026-11-01 |
| 33 | The existing-user picker on Setup is deferred until restore (D-3) or sync (M1c) can make it reachable; tracked as roadmap R-1 | 2026-11-01 |
| 34 | **Encryption moves into the M1a foundation, not last.** The owner approved building SQLCipher encryption (with the Keystore-wrapped key and the pre-migration backup) in the persistence foundation, slice A4b, before any ledger feature, instead of last as §16 item 8 orders ("app lock + encryption"). App lock stays late (slice H). Reason recorded in the plan (`docs/plans/2026-10-28-m1a-core-ledger.md`, section 2 and Q3): retrofitting SQLCipher onto a plaintext database needs a `sqlcipher_export` migration, and plaintext financial data would otherwise exist on the emulator or phone in the meantime | 2026-11-03 |
| 35 | **Itemised transactions.** Every transaction has one or more items carrying the category, tags and note, and the items always sum exactly to the amount (L-1, L-11). Tags live only on items. Limits: 50 items per transaction, 200 characters per item note. Statistics and graphs (roadmap R-5) come in M3, before invoice-to-items (roadmap R-4). Plan: `docs/plans/2026-11-10-itemised-transactions.md` | 2026-11-10 |
| 36 | **Release gate.** Because the app is written largely by AI agents, every release passes a pre-release review for security, privacy, stability and latency before it reaches a phone (§8.1, REL-1). It is a must-do check for every release. Its method is to be researched and planned (roadmap R-6) | 2026-11-16 |
| 37 | **Cobalt look.** The app adopts the Cobalt design as the default in light and dark: brand blue #2251FF for fills and icons (M3 control labels the one exception to "no blue text"), Manrope for text and Bricolage Grotesque for balances, white cards in Cobalt light, and the balance drawn on the blue card (reversing premium-look O2). Expenses use the default text colour; red is kept for negative balances and over-budget. Graphite, Midnight, Ivory and Aubergine stay as options. Plan: `docs/plans/2026-11-25-m1a-cobalt-redesign.md` | 2026-11-25 |
| 38 | **Tab bar now.** M1a gets a bottom tab bar (Home · Transactions · Accounts · More, with Budgets inserted after Transactions in slice D), reversing slice C Q2. Transactions becomes its own tab with a month strip, totals banner, filters and sort (modelled on Cashew); Home becomes a dashboard. Cobalt lands before slice C step C4a. Slice C plan amended 2026-11-25 | 2026-11-25 |
| 39 | **Improvement phases.** Observability, security hardening, optimisation and analytics are tracked as phases P-1..P-4 (§6.3). Each is planned later with its own architect plan. P-4 means measuring the app against §10; financial insights stay roadmap R-5. Plan: `docs/plans/2026-12-25-roadmap-improvement-phases.md` | 2026-12-25 |
| 40 | **Quick add without unlocking.** App lock stays, and a transaction can be added without unlocking the app, from a launcher shortcut or the lock screen. Anyone holding the unlocked phone can add entries and see account, category, tag and budget names, but not balances or history, and cannot edit or delete. Plan: `docs/plans/2026-12-26-m1a-slice-h-hardening.md` (HD17) | 2026-12-26 |
| 41 | **SQLCipher 4.17.0.** `sqlcipher-android` moves from 4.7.2 to 4.17.0 (bundled SQLite 3.53.3, past CVE-2025-6965 and the WAL-reset corruption bug). LibTomCrypt replaces OpenSSL, and opening the database is about 3.4 times slower in release builds on the emulator (88 to 297 ms). 4.18 and later are rejected: they need `compileSdk` 36 or 37 | 2026-12-27 |
| 6 | M2 sync is serverless (P2P is a "maybe"); each user uses their own email in M2 | from notes |

## 13. Open questions

Answered items are in the decisions log. Each remaining question has a proposed default that applies if not answered.

| # | Question | Proposed default |
|---|---|---|
| Q1 | Which banks, credit cards and UPI apps do **you and your spouse** use? Send redacted samples made with `tools/redact` (guide: `docs/guides/collecting-sample-messages.md`). **Owner will share later; kept open for planning.** Blocks the bank-specific parsers (M1b), not M1a. | Generic parser plus overrides for your banks only |
| Q2 | Which email senders carry alerts and statements? (**Owner will share later; kept open for planning.**) | Filter by a sender list you configure |

## 14. Milestone 2 — direction (not yet specified)

From the notes:
- Split transactions and attach them to **shared entities** (budget, goal, subscription, etc.) across users.
- **Sync without a centralised server** (P2P is a maybe).
- **Track balance and outstanding** of bank accounts, credit cards and loans, derived from **email**.
- **Each user uses their own email**, yet the household ledger still syncs.

Implications to keep in mind while building M1:
- The sync interface (Y-7) and operation-log data model must already assume multiple writers with distinct identities.
- Per-user identity (L-8) should exist in the schema from M1.
- Balances derived from email statements will need an "account balance checkpoint" concept that the ledger can reconcile against, so keep accounts as full entities from M1a.

## 15. Milestone 3 — placeholder

Insights; requirements deliberately open. To be specified after M1/M2 usage shows what questions the owner actually asks of the data.

Statistics and graphs across entities and interval types are already tracked as roadmap R-5 (§6.2).

## 16. Delivery constraints **[Confirmed]**

The owner builds **locally on their own machine** with their **Claude Pro plan**; cloud sessions and cloud credit are not part of the plan. The binding constraint is therefore the Pro plan's usage limits. Engineering rules for staying within them (graphify, model policy) are in `docs/TECHNICAL.md` §2, §4 and §8. Approach:

1. **Small vertical slices**, one per session, each ending with passing tests and a commit. M1a first; no M1b/M1c work until M1a is accepted.
2. **Keep the repo cheap to read.** `CLAUDE.md` holds architecture, conventions and commands; docs link instead of repeat; query the graphify graph before opening files.
3. **Deterministic, test-driven code** for parsers, matching, recurring, budget math and sync merge.
4. **Data-driven parsers.** A new bank format is a template plus a fixture, not a new code path.
5. **No broad "audit everything" sessions** and no unnecessary subagents. Research is done once and written to `docs/research/`.
6. **Stop points.** Every slice has a definition of done in advance; a slice that would overrun is cut down, not extended.
7. **Current step (S0):** commit decisions, docs and setup only: starter kit adopted, local setup guide, rules. No application code.
8. **Suggested slice order for M1a** after S0: schema + migrations + audit trail → accounts/categories/tags → transactions UI → budgets → recurring/subscriptions → loans/EMIs → goals → app lock + encryption. *(Encryption was moved ahead of this order, into the foundation slice A4b; app lock stays late, in slice H. See decision 34 in section 12.)*
