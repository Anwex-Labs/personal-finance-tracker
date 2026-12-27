package dev.imagh.pft.app.testing

import dev.imagh.pft.app.data.PftDatabase
import dev.imagh.pft.app.data.audit.AuditEntryMapper
import dev.imagh.pft.app.data.audit.RoomAuditLog
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.ledger.audit.AuditEntry
import dev.imagh.pft.ledger.audit.AuditLog
import dev.imagh.pft.ledger.fakes.TestClock
import dev.imagh.pft.ledger.identity.Identity
import java.time.Clock
import java.time.ZoneId

/**
 * The core object graph wired over a real [PftDatabase], the Room twin of core's `LedgerTestKit`
 * (which wires the in-memory fakes). An integration test starts with
 * `RoomTestKit(TestDatabase.create())` and drives the real services through Room.
 *
 * It delegates to [AppServices], the production wiring, so the tests exercise the same object graph
 * the app builds; it only adds the test clock and a few helpers.
 *
 * @param wrapClock wraps the test clock before the services see it, to give them a millisecond clock.
 * @param auditLog where audit entries go; defaults to the real [RoomAuditLog]. Pass a wrapper that
 *   fails to prove a failed audit write rolls the change back.
 */
class RoomTestKit(
    val database: PftDatabase,
    val auditLog: AuditLog = RoomAuditLog(database.auditDao()),
    wrapClock: (Clock) -> Clock = { it },
) {
    /** The test clock; advance or set it to test ordering and precision. */
    val clock = TestClock()

    /** The production wiring, over the clock as given or wrapped by [wrapClock] (for example `EpochMillis.clock`). */
    private val services = AppServices(database, wrapClock(clock), auditLog, zone = ZONE)

    /** Id generator on the services' clock. */
    val ids = services.ids

    /** The Room transaction runner. */
    val runner = services.runner

    /** Users and devices. */
    val identityRepository = services.identityRepository

    /** App settings. */
    val settingsRepository = services.settingsRepository

    /** Accounts. */
    val accountRepository = services.accountRepository

    /** Categories. */
    val categoryRepository = services.categoryRepository

    /** Tags. */
    val tagRepository = services.tagRepository

    /** Budgets with their scope join rows. */
    val budgetRepository = services.budgetRepository

    /** Budget limit revisions. */
    val budgetRevisionRepository = services.budgetRevisionRepository

    /** Recurring rules with their tags. */
    val recurringRuleRepository = services.recurringRuleRepository

    /** Recurring occurrences, one row per rule and due date. */
    val occurrenceRepository = services.occurrenceRepository

    /** Loans. */
    val loanRepository = services.loanRepository

    /** Goals. */
    val goalRepository = services.goalRepository

    /** Transactions. */
    val transactionRepository = services.transactionRepository

    /** Transaction lines with their tags. */
    val transactionLineRepository = services.transactionLineRepository

    /** Builds audit entries into [auditLog]. */
    val recorder = services.recorder

    /** First-run setup and current identity. */
    val identity = services.identity

    /** Audited runtime settings. */
    val settings = services.settings

    /** The audited write path every service uses. */
    val writer = services.writer

    /** Accounts: create, edit, archive, delete, restore and the lists. */
    val accounts = services.accounts

    /** Categories: create, edit, archive, delete, restore, reorder, the pickable list and the default seeding. */
    val categories = services.categories

    /** Tags: create, rename, archive, delete, restore, the lists and the picker list. */
    val tags = services.tags

    /** Transactions: create, edit, delete, restore, mark verified and read, each with its lines. */
    val transactions = services.transactions

    /** Transfers between two accounts: create and edit, the two legs written together. */
    val transfers = services.transfers

    /** First-run setup: the identity and the default categories in one transaction. */
    val firstRun = services.firstRun

    /** Budgets: create, edit, archive, unarchive, delete, restore, read, list and the assignable list. */
    val budgets = services.budgets

    /** Loans: create, edit, close, reopen, delete, restore and read one. */
    val loans = services.loans

    /** Goals: create, edit, archive, unarchive, delete, restore and read one. */
    val goals = services.goals

    /** Makes a transaction a goal contribution, and unlinks it. */
    val goalLinks = services.goalLinks

    /** The Goals list and a goal's detail with progress: reads only. */
    val goalOverview = services.goalOverview

    /** Links a transaction to a loan as an EMI or as the purchase converted into it, and unlinks it. */
    val loanLinks = services.loanLinks

    /** The loan list and a loan's detail with progress: reads only. */
    val loanOverview = services.loanOverview

    /** Recurring rules: create, edit, pause, resume, cancel, delete and restore. */
    val recurring = services.recurring

    /** A loan's EMI rule: create, sync, delete, restore (only `loanSchedules` calls it in the app). */
    val emiRules = services.emiRules

    /** A loan with its EMI schedule: create, edit, add a schedule, close, reopen, delete, restore and read. */
    val loanSchedules = services.loanSchedules

    /** Catch-up, confirm and skip of recurring dates. */
    val recurringCatchUp = services.recurringCatchUp

    /** The Recurring screen's lists, Home's reminder and a rule's detail. */
    val recurringOverview = services.recurringOverview

    /** The month list, search and balances. */
    val transactionQueries = services.transactionQueries

    /** The live expenses in a window, for budgets. */
    val spendingQueries = services.spendingQueries

    /** How each budget stands: overview, detail, history and Home's cards. */
    val budgetProgress = services.budgetProgress

    /** One transaction's audit history. */
    val auditQueries = services.auditQueries

    /** Names by id, deleted records included. */
    val recordNames = services.recordNames

    /** The name of a budget by id, deleted ones included. */
    val budgetNames = services.budgetNames

    /** The zone the tests read months in: [ZONE]. */
    val zone: ZoneId = services.zone

    /** Performs first-run setup as `Akash` on `Pixel` and returns that identity. */
    suspend fun initialise(): Identity = identity.initialise("Akash", "Pixel")

    /** The audit trail of one record, read back through the DAO and mapper. */
    suspend fun trailOf(
        entityType: String,
        entityId: String,
    ): List<AuditEntry> = database.auditDao().forEntity(entityType, entityId).map(AuditEntryMapper::toModel)

    companion object {
        /** Tests pin the owner's zone, so a boundary like 23:30 IST on the 31st is the same everywhere. */
        val ZONE: ZoneId = ZoneId.of("Asia/Kolkata")
    }
}
