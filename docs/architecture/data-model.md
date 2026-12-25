# Data model

The Room database `pft.db`: tables, conventions and the version table. Status: **schema v11 (plan
slice G, G2)**. Each later slice adds its tables through its own migration and a migration test and
updates this file in the same PR. The full table plan is in
`docs/plans/2026-10-28-m1a-core-ledger.md` §4; the encryption layer (SQLCipher, Keystore key) is
A4b and is described in [persistence-and-security.md](persistence-and-security.md).

Core models are the canonical shape. The Room entities in `app/.../data/` are persistence DTOs that
are mapped one-to-one to them, and core never sees them (CLAUDE.md §3.3).

## Conventions

| Topic | Rule |
|---|---|
| Money | `INTEGER` paise, never floating point. Amounts on transactions are positive; the sign comes from `direction` |
| Ids | 36-character UUID text (`Uuid7` or `NameBasedId`), primary key `id TEXT` |
| Time | epoch **milliseconds** UTC, `INTEGER`, stored exactly: `EpochMillis.of` refuses a finer instant instead of rounding it (so a stored entity always equals the one written, and `updated_at` equals the audit `at`). The app builds core's `Clock` with `EpochMillis.clock()` (A5) |
| Column names | explicit snake_case `@ColumnInfo(name = ...)`, equal to the keys of the model's `auditFields()` |
| Shared columns | `id`, `created_at`, `updated_at`, `created_by_user_id`, `created_on_device_id`, `deleted_at NULL`, `archived_at NULL` on every ledger entity table (`MetaColumns`, `@Embedded`). Entities declare `primaryKeys = ["id"]` themselves (Room does not count a key inside `@Embedded`) |
| Delete | soft delete only (`deleted_at`), hard delete never happens (INT-3) |
| Queries | Room DAOs only, every query parameterised, no `@RawQuery` |
| Schema changes | a `Migration` plus a `MigrationTestSupport` test per version; exported JSON in `app/schemas/<db class>/<version>.json` is committed; regenerate the [ER diagram](#entity-relationship-diagram) with `python3 tools/erdiagram/erdiagram.py` (the push hook `erdiagram-fresh` fails if it is stale) |

Every column must be audited or named in an explicit, reviewed allowlist. The test
`RoomAuditColumnsTest` enforces it by comparing `PRAGMA table_info` (minus the shared columns and the
allowlist) with the keys of a fully populated sample's `auditFields()`. A new table must be
registered in `AuditedTables` (test support) or the same test fails. Current allowlist (unchanged by `category` and `tag`):
`app_setting.key` (the setting's identifier, not an audited value) and `account.currency` (always
`INR`, not part of the model; the mapper writes it and refuses anything else on read).

**`keysStoredIn`: an audited value that is not a column.** A line's tags are rows of the join table
`transaction_line_tag`, so the line audits `tag_ids` (the sorted ids joined with `,`) with no `tag_ids`
column on `transaction_line`. The registry entry says so: `AuditedTable(..., keysStoredIn = mapOf("tag_ids"
to "transaction_line_tag"))` (audited key to the table that holds it). `AuditColumnsCheck` then accepts the
missing column only when **the holder table exists in the database and is listed in
`AuditedTables.notEntityTables`** (with its reason), and the sample audits the key; a misspelt table, an
unlisted table or a stale entry each fails. Join tables are not ledger entities: no meta columns, no
`AuditedTables.all` entry, and their rows are replaced rather than tombstoned (the audited diff of the
owning entity is the record). `recurring_rule.tag_ids` (E3) uses the same convention.

## Entity-relationship diagram

A quick visual of the current schema: every table, its columns (type, `PK`/`FK`, `nullable`) and the
foreign keys between them. The block below is **generated** from the latest exported schema JSON by
`tools/erdiagram`, so it never drifts from the real database — do not edit it by hand. Regenerate it
after any schema change with `python3 tools/erdiagram/erdiagram.py` (the push hook fails if it is stale).

<!-- BEGIN GENERATED: er-diagram (tools/erdiagram) -->

_Generated from `11.json` (schema v11) by `tools/erdiagram`. Do not edit by hand — run `python3 tools/erdiagram/erdiagram.py` after a schema change._

```mermaid
erDiagram
    user_profile {
        TEXT id PK
        TEXT display_name
    }
    device {
        TEXT id PK
        TEXT user_id FK
        TEXT label
    }
    app_setting {
        TEXT key PK
        TEXT value
        INTEGER updated_at
    }
    audit_entry {
        TEXT id PK
        TEXT entity_type
        TEXT entity_id
        TEXT action
        TEXT changes_json
        TEXT user_id
        TEXT device_id
        TEXT source
        INTEGER at
    }
    account {
        TEXT name
        TEXT type
        TEXT currency
        INTEGER opening_balance
        TEXT masked_identifier "nullable"
        TEXT issuer "nullable"
        TEXT id PK
        INTEGER created_at
        INTEGER updated_at
        TEXT created_by_user_id
        TEXT created_on_device_id
        INTEGER deleted_at "nullable"
        INTEGER archived_at "nullable"
    }
    category {
        TEXT parent_id FK "nullable"
        TEXT kind
        TEXT name
        TEXT colour
        TEXT icon_key "nullable"
        INTEGER sort_order
        TEXT system_key "nullable"
        TEXT id PK
        INTEGER created_at
        INTEGER updated_at
        TEXT created_by_user_id
        TEXT created_on_device_id
        INTEGER deleted_at "nullable"
        INTEGER archived_at "nullable"
    }
    tag {
        TEXT name
        TEXT id PK
        INTEGER created_at
        INTEGER updated_at
        TEXT created_by_user_id
        TEXT created_on_device_id
        INTEGER deleted_at "nullable"
        INTEGER archived_at "nullable"
    }
    ledger_transaction {
        TEXT type
        TEXT direction
        INTEGER amount
        INTEGER occurred_at
        TEXT account_id FK
        TEXT title "nullable"
        TEXT description "nullable"
        TEXT state
        TEXT source
        TEXT bank_ref "nullable"
        TEXT source_message_id "nullable"
        TEXT account_fragment "nullable"
        TEXT transfer_group_id "nullable"
        TEXT loan_id FK "nullable"
        TEXT neutralised_by_loan_id FK "nullable"
        TEXT goal_id FK "nullable"
        TEXT id PK
        INTEGER created_at
        INTEGER updated_at
        TEXT created_by_user_id
        TEXT created_on_device_id
        INTEGER deleted_at "nullable"
        INTEGER archived_at "nullable"
    }
    transaction_line {
        TEXT transaction_id FK
        INTEGER position
        INTEGER amount
        TEXT category_id FK "nullable"
        TEXT note "nullable"
        TEXT id PK
        INTEGER created_at
        INTEGER updated_at
        TEXT created_by_user_id
        TEXT created_on_device_id
        INTEGER deleted_at "nullable"
        INTEGER archived_at "nullable"
    }
    transaction_line_tag {
        TEXT line_id PK,FK
        TEXT tag_id PK,FK
    }
    transaction_fts {
        TEXT title "nullable"
        TEXT description "nullable"
    }
    transaction_line_fts {
        TEXT note "nullable"
    }
    budget {
        TEXT name
        TEXT period_type
        TEXT anchor_date
        TEXT custom_end_date "nullable"
        TEXT counting_mode
        TEXT scope_kind "nullable"
        INTEGER alert_threshold_bps
        TEXT id PK
        INTEGER created_at
        INTEGER updated_at
        TEXT created_by_user_id
        TEXT created_on_device_id
        INTEGER deleted_at "nullable"
        INTEGER archived_at "nullable"
    }
    budget_category {
        TEXT budget_id PK,FK
        TEXT category_id PK,FK
    }
    budget_tag {
        TEXT budget_id PK,FK
        TEXT tag_id PK,FK
    }
    budget_revision {
        TEXT budget_id FK
        TEXT effective_from
        INTEGER limit_amount
        TEXT id PK
        INTEGER created_at
        INTEGER updated_at
        TEXT created_by_user_id
        TEXT created_on_device_id
        INTEGER deleted_at "nullable"
        INTEGER archived_at "nullable"
    }
    budget_transaction {
        TEXT budget_id PK,FK
        TEXT transaction_id PK,FK
    }
    recurring_rule {
        TEXT name
        TEXT kind
        TEXT type
        INTEGER amount
        TEXT account_id FK
        TEXT to_account_id FK "nullable"
        TEXT category_id FK "nullable"
        TEXT frequency
        INTEGER repeat_every
        TEXT start_date
        TEXT end_date "nullable"
        INTEGER max_count "nullable"
        TEXT mode
        TEXT status
        TEXT status_since "nullable"
        TEXT loan_id FK "nullable"
        INTEGER anchor_day "nullable"
        TEXT id PK
        INTEGER created_at
        INTEGER updated_at
        TEXT created_by_user_id
        TEXT created_on_device_id
        INTEGER deleted_at "nullable"
        INTEGER archived_at "nullable"
    }
    recurring_rule_tag {
        TEXT rule_id PK,FK
        TEXT tag_id PK,FK
    }
    recurring_occurrence {
        TEXT rule_id FK
        TEXT due_date
        TEXT state
        TEXT transaction_id FK "nullable"
        TEXT id PK
        INTEGER created_at
        INTEGER updated_at
        TEXT created_by_user_id
        TEXT created_on_device_id
        INTEGER deleted_at "nullable"
        INTEGER archived_at "nullable"
    }
    loan {
        TEXT lender
        TEXT name "nullable"
        TEXT account_fragment "nullable"
        INTEGER emi_amount
        TEXT first_emi_date
        INTEGER tenure_months "nullable"
        INTEGER emis_before_tracking
        INTEGER principal "nullable"
        INTEGER interest_rate_bps "nullable"
        TEXT closed_on "nullable"
        TEXT id PK
        INTEGER created_at
        INTEGER updated_at
        TEXT created_by_user_id
        TEXT created_on_device_id
        INTEGER deleted_at "nullable"
        INTEGER archived_at "nullable"
    }
    goal {
        TEXT name
        INTEGER target_amount
        TEXT target_date "nullable"
        INTEGER saved_before_tracking
        TEXT id PK
        INTEGER created_at
        INTEGER updated_at
        TEXT created_by_user_id
        TEXT created_on_device_id
        INTEGER deleted_at "nullable"
        INTEGER archived_at "nullable"
    }

    user_profile ||--o{ device : "user_id"
    category ||--o{ category : "parent_id"
    account ||--o{ ledger_transaction : "account_id"
    loan ||--o{ ledger_transaction : "loan_id"
    loan ||--o{ ledger_transaction : "neutralised_by_loan_id"
    goal ||--o{ ledger_transaction : "goal_id"
    ledger_transaction ||--o{ transaction_line : "transaction_id"
    category ||--o{ transaction_line : "category_id"
    transaction_line ||--o{ transaction_line_tag : "line_id"
    tag ||--o{ transaction_line_tag : "tag_id"
    budget ||--o{ budget_category : "budget_id"
    category ||--o{ budget_category : "category_id"
    budget ||--o{ budget_tag : "budget_id"
    tag ||--o{ budget_tag : "tag_id"
    budget ||--o{ budget_revision : "budget_id"
    budget ||--o{ budget_transaction : "budget_id"
    ledger_transaction ||--o{ budget_transaction : "transaction_id"
    account ||--o{ recurring_rule : "account_id"
    account ||--o{ recurring_rule : "to_account_id"
    category ||--o{ recurring_rule : "category_id"
    loan ||--o{ recurring_rule : "loan_id"
    recurring_rule ||--o{ recurring_rule_tag : "rule_id"
    tag ||--o{ recurring_rule_tag : "tag_id"
    recurring_rule ||--o{ recurring_occurrence : "rule_id"
    ledger_transaction ||--o{ recurring_occurrence : "transaction_id"
```

<!-- END GENERATED: er-diagram -->

## Version 1 (A4a)

| Table | Columns | Notes |
|---|---|---|
| `user_profile` | `id` PK, `display_name` | A household member. Not a `LedgerEntity` (no shared columns, no soft delete): M1a never edits or removes a user |
| `device` | `id` PK, `user_id` FK -> `user_profile.id` (RESTRICT), `label` | One installation. Which device is *this* one is `app_setting('current_device_id')` |
| `app_setting` | `key` PK, `value`, `updated_at` | Runtime-varying values; changes are audited by `SettingsService` and the value appears in clear text in the trail, so non-sensitive values only |
| `audit_entry` | `id` PK, `entity_type`, `entity_id`, `action`, `changes_json`, `user_id`, `device_id`, `source`, `at`; index on (`entity_type`, `entity_id`) | The immutable audit trail (below) |

### The audit trail

`changes_json` is `{"<field>":{"old":<text or null>,"new":<text or null>}, ...}` in field order
(`AuditEntryMapper`, `org.json`). Unset sides are JSON `null`, which is different from the text
`"null"`. The shape is a contract between devices once sync exists, so it changes only with a versioned
migration. A row that cannot be parsed fails closed with a message that holds no row content.

`audit_entry` is **append-only in the database**. `AuditTriggers` installs two triggers (Room does not
model triggers) through a `RoomDatabase.Callback` that `PftDatabase.create` attaches, on **every open**
(a same-named trigger is dropped and re-created first): `audit_entry_no_update` and
`audit_entry_no_delete`, each `BEFORE ... ON audit_entry` with `RAISE(ABORT, 'audit_entry is
append-only')`, so any UPDATE or DELETE, from any code, fails with `SQLiteConstraintException`. The
DAO has only insert and select as well. The table has **no foreign keys** on purpose: the trail
must stay writable and intact whatever happens to the rows it describes. Limits: `DROP TABLE` and an
outside tool holding the key are not stopped; the encrypted file (A4b) is the protection against
others.

`PftDatabase.create` (`internal` to the app module) is the only way a database is built, so no caller can forget the triggers, and
a database that lost or had its triggers replaced (an old file, a bad migration, tampering) is repaired
on the next open. The exported schema JSON has no triggers, so `MigrationTestSupport` installs them when it
builds an old-version database and, after every migration, fails unless all triggers exist and still
refuse to update or delete a seeded audit row. A migration that rebuilds `audit_entry` must re-create
them.

## Version 2 (B1c)

| Table | Columns | Notes |
|---|---|---|
| `account` | shared columns (below), `name`, `type` (the `AccountType` name), `currency` (always `INR`), `opening_balance` (signed paise), `masked_identifier` NULL (last four digits), `issuer` NULL | A place money is kept (PRD L-4). No stored balance (INT-6): the balance is the opening balance plus the account's transactions, computed in slice C. No foreign keys and no index (tens of rows) |

- **`currency` fails closed.** `AccountMapper` always writes `INR` and throws on read for any other
  value, naming the column and never the value. It is outside `auditFields()` because it is not on the
  core model; the audit-columns test carries it as a reviewed allowlist entry.
- **No `CHECK` constraints and no partial indexes, anywhere.** Room cannot declare either on an
  `@Entity`, so one added only in a migration would exist in upgraded databases and not in fresh
  installs. Invariants that SQL would enforce (INR, the name rules, balance bounds) live in core
  services and mappers instead (plan 2026-11-10 §2, learnings 2026-11-10).
- **Migration `1 -> 2`** is one `CREATE TABLE IF NOT EXISTS` copied verbatim from Room's exported
  `schemas/.../2.json` (table name filled in), so an upgraded table is identical to a fresh one;
  `MigrationTest.migrate1To2` validates it against that schema and checks the audit triggers survived.
  Room writes the embedded shared columns **last** in the statement; the order is not part of the
  contract.
- Two instrumented tests run it on the encrypted file (`EncryptedMigrationTest`, see
  [persistence-and-security.md](persistence-and-security.md)).

## Version 3 (B3b)

| Table | Columns | Notes |
|---|---|---|
| `category` | shared columns, `parent_id` NULL (FK -> `category.id`), `kind` (the `CategoryKind` name), `name`, `colour` (the palette **key**, `coral`), `icon_key` NULL (`sym:<key>` or `emoji:<text>`), `sort_order` (INTEGER), `system_key` NULL (the `SystemCategory` name) | A group for the items of a transaction (PRD L-2), two levels. Indexes: `index_category_parent_id` on `parent_id` (Room requires one for the key) and **unique** `index_category_system_key` on `system_key` (SQLite allows many NULLs, so only system categories take part: at most one `LOAN_EMI` row, tombstones included) |

- **Every column is audited; the allowlist did not grow.** The audit trail names `colour` by its enum
  name (`CORAL`, like `kind` and `system_key`) while the column holds the key (`coral`): the audit-columns
  test compares column names only, and the owner confirmed the difference.
- **Foreign key `parent_id -> category(id)`, no `ON DELETE` action** (rows are tombstoned, never
  removed). **Result of the plan's [Verify]: SQLite enforces it.** Room turns `PRAGMA foreign_keys` on, so
  an insert whose `parent_id` does not exist fails with `SQLiteConstraintException`.
  `RoomCategoryForeignKeyTest` pins it on the framework SQLite (Robolectric) and
  `EncryptedDatabaseTest.foreignKeysAreEnforcedOnTheEncryptedDatabase` on SQLCipher (`pft35`). The
  guard is still two layers: `CategoryService` validates the parent (live, top-level, same kind) in the
  write transaction, and the database refuses a dangling reference whatever the service does. Because
  the key is enforced, **a migration or a later table rebuild that inserts a child before its parent
  fails**; insert parents first.
- **No `CHECK` constraints and no partial indexes, and why.** Room creates a fresh database's tables
  from the `@Entity` classes and cannot declare a `CHECK` or a `WHERE` index there, so one written only
  into a migration would exist in upgraded databases and not in fresh installs: the two would silently
  enforce different rules. So the rules SQL would have enforced live in core (`currency = 'INR'`, the name
  rules, balance bounds, two levels, kind and parent fixed, and **name uniqueness among live siblings**,
  checked case-insensitively inside the write transaction), and the schema holds only what Room can
  declare on both paths: types, `NOT NULL`, the foreign key, plain and unique indexes.
- **No default categories in the migration.** First-run setup creates them (`FirstRunService`, one
  transaction with the identity). A database that already has an identity when it migrates to v3 stays
  without them (owner decision Q4: no launch-time seeding; only dev installs existed).
- **Migration `2 -> 3`** is the `CREATE TABLE` and two `CREATE INDEX` statements copied from the
  exported `schemas/.../3.json`; `MigrationTest.migrate2To3` starts from a v2 database with an account
  row, validates the result against that schema, and checks the columns, both indexes (and which is
  unique), the key, the account row and the audit triggers. A second test inserts into the migrated table
  and gets the dangling-parent and second-system-key refusals.

## Version 4 (B5a)

| Table | Columns | Notes |
|---|---|---|
| `tag` | shared columns, `name` | A free-form label for the items of a transaction (PRD L-3). A name and nothing else: no colour, icon or order. No foreign keys and **no index** (tens of rows). The link from an item to its tags is `transaction_line_tag` (v5) |

- **Name uniqueness is a core rule, not a table rule.** The plan says "unique among live tags, ignoring
  case". SQL could only say that with a partial unique index (`WHERE deleted_at IS NULL`) or a `NOCASE`
  collation (ASCII only, so `Éclair` and `éCLAIR` would differ); Room can declare neither on an `@Entity`,
  so there is none (see the version 3 note above). `TagService` compares `Validation.nameKey` (trimmed,
  lower-cased with `Locale.ROOT`) over the live tags inside the write transaction, archived tags count,
  deleted ones do not, and `restore` checks again. The migrated table and a fresh one are identical, and
  the table itself would accept two tags with the same name.
- **Every column is audited; the allowlist did not grow** (`tag` is registered in `AuditedTables` with a
  fully populated sample and no allowlist entry).
- **Migration `3 -> 4`** is the single `CREATE TABLE` copied from the exported `schemas/.../4.json`;
  `MigrationTest.migrate3To4` starts from a v3 database with an account row and a (top-level) category
  row, validates the result against that schema, and checks the columns, that no index or key was added,
  the surviving rows and the audit triggers. Nothing is seeded: tags start empty.

## Version 5 (C1c)

| Table | Columns | Notes |
|---|---|---|
| `ledger_transaction` | shared columns, `type`, `direction`, `amount` (positive paise), `occurred_at` (epoch ms), `account_id` (FK -> `account.id`), `title` NULL, `description` NULL, `state`, `source`, `bank_ref` NULL, `source_message_id` NULL, `account_fragment` NULL, `transfer_group_id` NULL | One payment fact (PRD L-1, L-9): what moved, how much, when, on which account. **No `category_id`, no tag column and no `recurring_rule_id`**: classification lives on lines. `type`, `direction`, `state` and `source` are enum names. Indexes `index_ledger_transaction_occurred_at`, `..._account_id_occurred_at` (also serves the foreign key) and `..._transfer_group_id` |
| `transaction_line` | shared columns, `transaction_id` (FK -> `ledger_transaction.id`), `position` (from 1, display order only), `amount` (positive paise), `category_id` NULL (FK -> `category.id`), `note` NULL | One item of a transaction (PRD L-11): its own category, tags and note. `archived_at` is never set for a line. Indexes on `transaction_id` and `category_id` |
| `transaction_line_tag` | `line_id` (FK -> `transaction_line.id`), `tag_id` (FK -> `tag.id`); primary key `(line_id, tag_id)` | Which tags a line carries. **A join table, not an entity** (see `keysStoredIn` above): audited as the line's `tag_ids`, rows replaced when the tag set changes. Index on `tag_id` (the in-use check of C1d) |

- **No index added for the C3c reads (sort, person filter, `recent`, month span).** The existing
  `ledger_transaction` indexes still serve them at household scale (a few thousand rows). The month and
  the search window use `occurred_at`, as before; `recent(n)` reads the newest rows from the same index
  (`ORDER BY occurred_at DESC LIMIT`); `entryMonthSpan` is `MIN`/`MAX(occurred_at)` over the live rows, one pass (the `deleted_at` condition keeps SQLite from answering it from the index ends).
  A sort by `created_at`, `updated_at`, `amount` or `title`, and the `created_by_user_id` filter, scan the
  month or search window and sort it in memory, which is cheap at that size; a transfer's group `MIN`/`MAX`
  for `CREATED` and `UPDATED` is one lookup on the `transfer_group_id` index per row. Revisit with an index
  only if a measurement shows a read too slow (YAGNI); a new index would be a migration.
- **No `CHECK` and no `ON DELETE` action, as for `category`.** Room cannot declare a `CHECK` on an
  `@Entity`, so `amount > 0` and `position > 0` would exist only in migrated databases; the plans' `CHECK`
  wording is the rule, not the schema. Core validates before writing and the mappers **fail closed** on an
  unknown `type`, `direction`, `state` or `source` and on a non-positive amount or position (the message
  names the column, never the value). Foreign keys use Room's default action: rows are tombstoned, never
  removed, and SQLite enforces the keys on both engines. There is no unique index on
  `(transaction_id, position)` either: Room cannot declare a partial one, and positions are display order.
- **Why the line-sum invariant is not a trigger.** The invariant (a live transaction has at least one live
  line, and its live lines add up to its amount, CLAUDE.md §3.8) holds between operations, not between
  statements: an edit updates line 1, then inserts lines 2 and 3, and SQLite has no deferred cross-row
  `CHECK`, so an immediate trigger would fire on a correct intermediate state and refuse legitimate edits.
  Core enforces it instead: `Breakdown` before anything is written, and a re-read of the stored lines
  before commit that fails closed (and rolls the transaction back) on a mismatch. A database-level check
  stays visible through `TransactionLineDao.breakdownMismatchCount()`: live transactions with no live line
  or with live lines that do not sum to the amount (a tombstoned transaction is not counted; a tombstoned
  line does not count towards the sum). It is 0 whenever only `TransactionService` has written, and the
  Room integration tests assert that after every scenario and that a raw-SQL line planted by the test
  makes it 1.
- **A line and its tags are one write.** `RoomTransactionLineRepository` writes the line row and its
  `transaction_line_tag` rows in one Room transaction (it nests inside the service's), and `update`
  replaces the tag set. A tag id with no row fails the foreign key and rolls back the whole service
  transaction: the transaction row, every line and every audit entry (INT-4).
- **Every column is audited; the allowlist did not grow.** `ledger_transaction` and `transaction_line` are
  registered with fully populated samples and no allowlist entry; `transaction_line.tag_ids` uses
  `keysStoredIn`, and `transaction_line_tag` is a listed non-entity table.
- **Migration `4 -> 5`** is the three `CREATE TABLE` statements and their five indexes copied from the
  exported `schemas/.../5.json`, in parent-first order. `MigrationTest.migrate4To5` starts from a v4
  database with an account, a category and a tag (parents seeded before children), validates the result
  against that schema, and checks the columns, that the new tables are empty, the indexes and keys, the
  surviving rows and the audit triggers. Nothing is seeded.

## Version 6 (C3b)

| Table | Columns | Notes |
|---|---|---|
| `transaction_fts` | `title`, `description` (FTS4, `tokenize=unicode61`, `content=ledger_transaction`) | The full-text index over a transaction's two free texts. **Derived and unaudited**: no meta columns, a searchable copy of text `ledger_transaction` already stores and audits |
| `transaction_line_fts` | `note` (FTS4, `unicode61`, `content=transaction_line`) | The same for a line's note |

- **External content, kept in step by Room's triggers.** Each index stores only its own terms; the text stays
  in the content table. Room installs four triggers per index on the content table (before update and before
  delete remove the old entry, after update and after insert add the new one), so an edited title or note
  re-indexes and no repository writes the index. A tombstone is an `UPDATE` of `deleted_at`, so a deleted
  row **stays in the index**: search filters tombstones on the content tables (`t.deleted_at IS NULL`,
  `n.deleted_at IS NULL`), never in the index. (Room 2.7.1 accepts `contentEntity` on an entity whose key is
  a TEXT `id`; the D6 fallback was not needed.)
- **The join is on `rowid`, and `rowid` can move (the rebuild rule).** An index row's `docid` is the content
  row's implicit `rowid`. Our ids are TEXT, so `rowid` is not an alias of the key, and SQLite's documentation
  says `VACUUM` (and so `VACUUM INTO`, and an export built from either) may renumber it. **Anything that runs
  `VACUUM`, `VACUUM INTO` or an export must afterwards run `TransactionFts.REBUILD`**, the two statements
  `INSERT INTO <fts>(<fts>) VALUES('rebuild')`, or search points at the wrong rows (D-2 and D-3 own that
  call). On the SQLite versions tested (3.44.3 framework, SQLCipher's bundled one) `VACUUM` kept the rowids,
  so the rule is defensive; `RoomFtsIntegrationTest` and `EncryptedFtsTest` pin that a rebuild restores every
  match, including after a deliberately emptied index.
- **Migrations and the sync triggers.** Room drops the content-sync triggers before a migration runs
  (`onPreMigrate`) and recreates them only afterwards (`onPostMigrate`). So **a migration that writes or
  rebuilds either content table ends with the two `rebuild` statements** (no trigger indexes its rows), and in
  production it is `onPostMigrate`, not the migration, that gives a migrated database its triggers. The
  triggers copied into `MIGRATION_5_6` keep a migrated database identical to a fresh one and serve
  `MigrationTestHelper`, which runs no callbacks.
- **Tokenizer.** Both tables are `unicode61` with `tokenchars=` set to the Devanagari combining marks
  (`TransactionFts.DEVANAGARI_MARKS`; `unicode61` treats marks as separators, which would split "किराना" into
  single consonants). Only Devanagari: other Indic scripts need the same, and changing a tokenizer is a drop,
  recreate and `rebuild` migration.
- **Shadow tables.** FTS4 adds `<fts>_segments`, `_segdir`, `_docsize` and `_stat` per index (no `_content`:
  the content is external). `AuditedTables.notEntityTables` lists the two indexes and the eight shadow tables
  one by one, with the reason; there is no name pattern, so a stray table cannot hide behind one.
- **Input rule.** Only `SearchText.toMatchTerms` output is ever matched, always as a bound parameter, and the
  column a `MATCH` is limited to is a fixed SQL fragment. See `persistence-and-security.md` (*Full-text
  search input*). The query syntax is `"word*"` per word (a quoted phrase with the star **inside** the quotes;
  `"word"*` is an exact word on FTS4) and a column-restricted `title MATCH ?`; the column-qualified phrase
  `title:"word*"` is not accepted by FTS4, so it is not used.
- **Migration `5 -> 6`** is the two `CREATE VIRTUAL TABLE` statements and the eight triggers copied from the
  exported `schemas/.../6.json` (the tables with their `tokenchars`), then the two `rebuild` statements that
  index the rows written at v5. Room's schema validation does not look at triggers, so
  `MigrationTest.migrate5To6` checks them by writing, updating and deleting through them (reading the index
  alone after a delete), compares the stored `sql` of the tables and triggers with a fresh v6 database's, and
  checks the backfill.

## Version 7 (D3)

| Table | Columns | Notes |
|---|---|---|
| `budget` | `MetaColumns`; `name`; `period_type` (WEEKLY/MONTHLY/YEARLY/CUSTOM/NONE, enum name); `anchor_date` (ISO `yyyy-MM-dd`); `custom_end_date` (ISO, null); `counting_mode` (AUTO/MANUAL); `scope_kind` (OVERALL/SELECTED for AUTO, null for MANUAL); `alert_threshold_bps` (INTEGER) | One row per budget, the Room twin of core's `Budget`. PK `id`, no foreign key. The scope ids are **not** here (see the join tables). **No `CHECK`**: the shape rules live in core and `BudgetMapper` |
| `budget_category` | `budget_id`, `category_id` | An AUTO budget's scoped categories. **Join table, not a ledger entity** (no meta columns, listed in `AuditedTables.notEntityTables`), audited as the budget's `category_ids`. PK `(budget_id, category_id)`, foreign keys to `budget` and `category` (no `onDelete`), index on `category_id` |
| `budget_tag` | `budget_id`, `tag_id` | An AUTO budget's scoped tags, the same shape, audited as `tag_ids`. PK `(budget_id, tag_id)`, foreign keys to `budget` and `tag`, index on `tag_id` |
| `budget_revision` | `MetaColumns`; `budget_id`; `effective_from` (ISO date); `limit_amount` (INTEGER, positive paise) | One row per `(budget, effective date)`: the limit that applies from a date on (B-4). PK `id` (deterministic, BD6: a second edit in a period updates the same row), foreign key to `budget` (no `onDelete`: a deleted budget keeps its revisions), index `(budget_id, effective_from)`. The `> 0` rule lives in core and `BudgetRevisionMapper`, not a `CHECK` |
| `budget_transaction` | `budget_id`, `transaction_id` | Which transactions are manually assigned to a budget (BD16). **Join table, not a ledger entity**, owned by the **transaction**: `RoomTransactionRepository` writes it (D3b) in the same Room transaction as the `ledger_transaction` row (insert, and on update it replaces the transaction's rows as a set), audited as the transaction's `budget_ids` (the sorted ids joined with `,`) through `keysStoredIn` on `ledger_transaction`. Every read that builds a `LedgerTransaction` fills `budgetIds` (`get`, `legsOfGroup`, and the month, search, recent and spending reads through `TransactionQuerySql.budgetLinks`, joined to the same match as lines and tags with bound arguments only). Delete and restore of a transaction, and the deletion of a budget, leave its rows. PK `(budget_id, transaction_id)`, foreign keys to `budget` and `ledger_transaction`, index on `transaction_id` |

- **Canonical schema.** The core models (`Budget`, `BudgetRevision`) are canonical; the Room entities are
  persistence DTOs. The scope of an AUTO budget is one `BudgetScope` in core but two join tables in Room
  (an either-or nullable pair would need a `CHECK` Room cannot declare, so two tables mirror
  `transaction_line_tag`).
- **No `CHECK`, no partial index: the rules live in core and the mappers.** `BudgetMapper.toModel(row,
  categoryIds, tagIds)` and `BudgetRevisionMapper.toModel` **fail closed** (`IllegalStateException` naming
  the **column**, never the value) on an unknown `period_type`/`counting_mode`/`scope_kind`, an unparsable
  `anchor_date`/`effective_from`/`custom_end_date`, a `CUSTOM` budget without `custom_end_date` (or any
  other type, NONE included, with one), a `scope_kind` that disagrees with the join rows (SELECTED with no
  rows, OVERALL with rows, AUTO with a null kind, a MANUAL budget with a kind or any scope row), a
  threshold outside `1..10_000` and a non-positive `limit_amount`. Each check is independent, so no one
  masks another.
- **The join write is atomic.** `RoomBudgetRepository` writes the budget row and its scope join rows in
  one `runner.inTransaction` (it nests inside the service's), and `update` replaces the scope (delete, then
  insert) because join rows are not entities; a bad scope id rolls the whole write back.
- **FTS.** The migration writes no full-text content table (`budget_transaction` is a new table, not a
  column on `ledger_transaction`), so it needs no `rebuild`. Room's eight content-sync triggers (v6) are
  untouched by it; the migration test still expects them present after `6 -> 7`.
- **Migration `6 -> 7`** is the five `CREATE TABLE` statements with their indexes and foreign keys (a child
  after its parent), copied from the exported `schemas/.../7.json`. It seeds nothing and changes no old row.
  `MigrationTest.migrate6To7` checks the column sets, the indexes and keys, that foreign keys refuse
  dangling references, that the v6 rows and audit triggers survive, and that the FTS sync triggers are
  still present.

## Version 8 (E3)

| Table | Columns | Notes |
|---|---|---|
| `recurring_rule` | `MetaColumns`; `name`; `kind` (RECURRING/SUBSCRIPTION, enum name); `type` (EXPENSE/INCOME/TRANSFER); `amount` (INTEGER, positive paise); `account_id`; `to_account_id` (null unless TRANSFER); `category_id` (null); `frequency` (enum name); `repeat_every` (INTEGER); `start_date` (ISO `yyyy-MM-dd`); `end_date` (ISO, null); `max_count` (INTEGER, null); `mode` (AUTO/CONFIRM); `status` (enum name); `status_since` (ISO, null); added later: `loan_id` (v9), `anchor_day` (v10) | One row per rule, the Room twin of core's `RecurringRule`. PK `id`, foreign keys `account_id` and `to_account_id` to `account` and `category_id` to `category` (no `onDelete`), an index on each of the three. `archived_at` is unused (always null). The tags are **not** here (see `recurring_rule_tag`). **No `CHECK`** |
| `recurring_rule_tag` | `rule_id`, `tag_id` | A rule's tags. **Join table, not a ledger entity** (no meta columns, listed in `AuditedTables.notEntityTables`), audited as the rule's `tag_ids` through `keysStoredIn` on `recurring_rule` (the convention described above). PK `(rule_id, tag_id)`, foreign keys to `recurring_rule` and `tag`, index on `tag_id`. `RoomRecurringRuleRepository` writes it in the same `runner.inTransaction` as the rule row |
| `recurring_occurrence` | `MetaColumns`; `rule_id`; `due_date` (ISO date); `state` (enum name); `transaction_id` (null) | One row per `(rule, due date)`: what became of that date (waiting, created, skipped). PK `id` (deterministic from the rule and the date, ED6), foreign keys `rule_id` to `recurring_rule` and `transaction_id` to `ledger_transaction` (no `onDelete`). **Unique** index `(rule_id, due_date)`, and an index on `transaction_id` |

- **`ledger_transaction` is unchanged.** The plan's first idea, a `recurring_rule_id` column on the
  transaction, was rejected (plan §2.2 item 2: a second source of truth, a new audited field on every
  transaction read path, and an `ALTER` on the full-text content table). The link from a generated
  transaction to its rule is `recurring_occurrence.transaction_id`, which is **indexed** so "which rule made
  this transaction" is a lookup, not a scan.
- **The unique index is the one constraint the database enforces.** `(rule_id, due_date)` keeps two
  concurrent catch-ups from writing a date twice. A duplicate surfaces as `SQLiteConstraintException` on
  **insert and on update** (an update that moves an occurrence onto a date its rule already has). The
  catch-up rolls that date back and retries it next time.
- **No `CHECK`, no `ON DELETE`: the rules live in core and the mappers.** `RecurringRuleMapper` and
  `OccurrenceMapper` **fail closed** (`IllegalStateException` naming the column, never the value) on an
  unknown enum name, an unparsable date, a non-positive amount or `repeat_every`, a TRANSFER without
  `to_account_id`, an ACTIVE rule with `status_since`, both `end_date` and `max_count`, and a CREATED
  occurrence without a `transaction_id` (or any other state with one).
- **FTS.** The migration writes no full-text content table, so it needs no `rebuild`.
- **Migration `7 -> 8`** is the three `CREATE TABLE` statements with their indexes and foreign keys (a
  parent before its child), copied from the exported `schemas/.../8.json`. It seeds nothing and changes no
  old row. `MigrationTest` checks it the way it checks `6 -> 7`.

## Version 9 (F2)

| Table | Columns | Notes |
|---|---|---|
| `loan` | `MetaColumns`; `lender`; `name` (null); `account_fragment` (null); `emi_amount` (INTEGER, positive paise); `first_emi_date` (ISO date); `tenure_months` (null); `emis_before_tracking`; `principal` (null); `interest_rate_bps` (null); `closed_on` (ISO date, null while open) | A borrowing repaid in EMIs. Audit type `loan` |
| `ledger_transaction` (added columns) | `loan_id` (null, FK `loan(id)`, indexed); `neutralised_by_loan_id` (null, FK `loan(id)`, indexed) | The loan this expense is an EMI of; the loan this purchase was converted into |
| `recurring_rule` (added column) | `loan_id` (null, FK `loan(id)`, indexed) | Set exactly when `kind = EMI`. F5a reads it with `rulesOfLoan(loanId)` (deleted rules included) over this index; no schema change |

- **The link invariant.** At most one of a transaction's two links is set, and only on an expense; an EMI rule is
  exactly a rule with a `loan_id`, and is an expense. Core's `init` enforces it, the mappers fail closed
  (naming the column, never a value). No `CHECK`, no `ON DELETE` (rows are tombstoned).
- **`ALTER TABLE ... ADD COLUMN`, never a rebuild.** `ledger_transaction` is the content table of
  `transaction_fts`, which joins on its implicit `rowid`: copying the table would renumber rows and need an FTS
  `rebuild`. `ADD COLUMN ... REFERENCES loan(id)` (NULL default) keeps every row and rowid and passes Room's schema
  validation. Room drops its eight content-sync triggers before the migration and recreates them after.
- **Migration `8 -> 9`** is one `CREATE TABLE` and three `ALTER TABLE ADD COLUMN` with their indexes, copied from
  the exported `schemas/.../9.json`. It seeds nothing and changes no old row. `MigrationTest.migrate8To9` checks
  the columns, indexes and keys, the audit and FTS triggers, and that a v8 title is still found; the file-database
  test through `PftDatabase.create` covers the real path.

## Version 10 (F5d)

| Table | Columns | Notes |
|---|---|---|
| `recurring_rule` (added column) | `anchor_day` (INTEGER, null) | The real day of the month (29 to 31) when `start_date` was clamped to a short month's last day; null means the start's own day. Set at creation only, by `EmiRuleWriter`, so only an EMI rule of a loan whose first EMI is on the 29th to 31st has one. Audited as `anchor_day` |

- **Canonical form, checked in core and the mapper (no `CHECK`).** MONTHLY or YEARLY only, `start_date` the last
  day of its month, and `start day < anchor_day <= 31`, so an anchor never repeats the start's own day.
  `RecurrenceSchedule.validated()` owns the rules; `RecurringRuleMapper` fails closed in two stages
  (`requireAnchorConsistent`): the schedule without the anchor must be in limits, then the anchor must be canonical,
  naming `anchor_day` (never the value), so a bad anchor is not blamed on the rest of the schedule.
- **Migration `9 -> 10`** is one `ALTER TABLE recurring_rule ADD COLUMN anchor_day INTEGER`, copied from the exported
  `schemas/.../10.json`. It writes nothing and **back-fills nothing**: every existing rule keeps its dates and nothing is
  back-dated or auto-skipped. `MigrationTest.migrate9To10` checks the column, the surviving rows, the FTS triggers and the
  audit triggers; a v9 file database opened through `PftDatabase.create` keeps its rules' catch-up dates.

## Version 11 (G2)

| Table | Columns | Notes |
|---|---|---|
| `goal` | `MetaColumns` (incl. `archived_at`); `name` (TEXT); `target_amount` (INTEGER, positive paise); `target_date` (ISO date, null); `saved_before_tracking` (INTEGER paise, zero or more) | An amount being saved towards. Primary key `id`; no other index, no `CHECK`, no foreign key. Audit type `goal`; every column is audited |
| `ledger_transaction` (added column) | `goal_id` (TEXT, null, FK `goal(id)`, indexed) | The goal this transaction contributes to. Audited as `goal_id` |

- **Name uniqueness is in core** (`GoalService`, among goals that are not deleted); the table has no unique index.
  What has been saved is never stored.
- **The link rules.** A transfer counts once, on its incoming leg, and a converted purchase is never a contribution,
  so `goal_id` is refused on a transfer leg that is not incoming and beside `neutralised_by_loan_id`. `goal_id`
  with `loan_id` is allowed (an EMI can be a contribution). Core's `LedgerTransaction.init` enforces both.
  Only core's `GoalLinks` writes `goal_id` (G3); it also refuses an archived or deleted goal, and
  `LoanLinks.markConverted` refuses a row that has one (`GoalLinked`). Contributions are read by `linkedToGoal`
  (live rows, budget ids filled); core's
  `GoalOverview` (G4) reads them for the goal lists and detail, and progress is computed there, never stored.
- **Mappers fail closed** (`IllegalStateException` naming the column, never the value): `GoalMapper` on an amount
  outside its range (`target_amount` `1..MAX_AMOUNT`, `saved_before_tracking` `0..MAX_AMOUNT`) and on an
  unparsable `target_date`; `LedgerTransactionMapper` on the two link rules above.
- **Migration `10 -> 11`** is one `CREATE TABLE`, one `ALTER TABLE ledger_transaction ADD COLUMN goal_id TEXT
  REFERENCES goal(id)` and its index, copied from the exported `schemas/.../11.json`. As in `8 -> 9`, the content
  table of `transaction_fts` is never rebuilt, and no content row is written, so there is no FTS `rebuild`. Nothing
  is seeded or back-filled: `goal_id` is null on every existing row.

## Version table

| Version | Slice | Adds |
|---|---|---|
| 1 | A4a | `user_profile`, `device`, `app_setting`, `audit_entry` and the audit triggers |
| 2 | B1c | `account` (built) |
| 3 | B3b | `category` (built) |
| 4 | B5a | `tag` (built) |
| 5 | C1c | `ledger_transaction`, `transaction_line`, `transaction_line_tag` (built) |
| 6 | C3b | `transaction_fts`, `transaction_line_fts` (built) |
| 7 | D3 | `budget`, `budget_category`, `budget_tag`, `budget_revision`, `budget_transaction` (built) |
| 8 | E3 | `recurring_rule`, `recurring_rule_tag`, `recurring_occurrence` (built; `ledger_transaction` unchanged) |
| 9 | F2 | `loan`; `ledger_transaction.loan_id`, `neutralised_by_loan_id`; `recurring_rule.loan_id` (built) |
| 10 | F5d | `recurring_rule.anchor_day` (built) |
| 11 | G2 | `goal`; `ledger_transaction.goal_id` (built) |

`tag` has its own migration (v4, slice B5a; plan 2026-11-10 D3), so every later slice is one version higher than the M1a plan first numbered it (C1 is v5 … G2 is v11: F5d took v10 for the EMI anchor day); the M1a plan and the itemised-transactions plan were renumbered to match in the B-final PR. Every row in the table is built; the next free version is v12. Versions 5 and 6 follow the itemised-transactions amendment (`docs/plans/2026-11-10-itemised-transactions.md` §4): category and tags live on transaction lines, whose amounts always sum to the transaction amount. Those plans still write `CHECK (amount > 0)` and `CHECK (position > 0)` for the new tables: per the rule above, C1 enforces them in core and the mappers instead (version 5 above).
