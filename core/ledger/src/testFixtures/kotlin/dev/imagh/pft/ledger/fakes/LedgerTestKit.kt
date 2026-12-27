package dev.imagh.pft.ledger.fakes

import dev.imagh.pft.ledger.account.AccountService
import dev.imagh.pft.ledger.audit.AuditLog
import dev.imagh.pft.ledger.audit.AuditRecorder
import dev.imagh.pft.ledger.audit.AuditedWriter
import dev.imagh.pft.ledger.category.CategoryService
import dev.imagh.pft.ledger.goal.GoalLinks
import dev.imagh.pft.ledger.goal.GoalOverview
import dev.imagh.pft.ledger.goal.GoalService
import dev.imagh.pft.ledger.identity.Identity
import dev.imagh.pft.ledger.identity.IdentityService
import dev.imagh.pft.ledger.ids.Uuid7
import dev.imagh.pft.ledger.loan.LoanLinks
import dev.imagh.pft.ledger.loan.LoanOverview
import dev.imagh.pft.ledger.loan.LoanService
import dev.imagh.pft.ledger.settings.SettingsService
import dev.imagh.pft.ledger.setup.FirstRunService
import dev.imagh.pft.ledger.tag.TagService
import dev.imagh.pft.ledger.transaction.TransactionLines
import dev.imagh.pft.ledger.transaction.TransactionService
import dev.imagh.pft.ledger.transaction.TransferService

/**
 * The core object graph wired over in-memory fakes, so a service test starts with one line
 * (`val kit = LedgerTestKit()`) instead of re-wiring runner, clock, ids and repositories.
 *
 * Later slices construct their service from these parts and add their fake repository with
 * `kit.store.newStore(...)`.
 */
class LedgerTestKit {
    /** Fake persistence and runner. */
    val store = InMemoryLedgerStore()

    /** The clock behind every timestamp and id; advance it to test ordering. */
    val clock = TestClock()

    /** Id generator on [clock]. */
    val ids = Uuid7(clock)

    /** Users and devices. */
    val identityRepository = InMemoryIdentityRepository(store)

    /** App settings. */
    val settingsRepository = InMemoryAppSettingsRepository(store)

    /** Accounts. */
    val accountRepository = InMemoryAccountRepository(store)

    /** Categories. */
    val categoryRepository = InMemoryCategoryRepository(store)

    /** Tags. */
    val tagRepository = InMemoryTagRepository(store)

    /** Transactions (the payment facts). */
    val transactionRepository = InMemoryTransactionRepository(store)

    /** Transaction lines (items). */
    val transactionLineRepository = InMemoryTransactionLineRepository(store, transactionRepository)

    /** Loans (slice F). */
    val loanRepository = InMemoryLoanRepository(store)

    /** Goals (slice G). */
    val goalRepository = InMemoryGoalRepository(store)

    /** The budgets a transaction may be assigned to; declare each one a test uses (plan BD14). */
    val assignableBudgets = InMemoryAssignableBudgets()

    /** Builds audit entries into [InMemoryLedgerStore.auditLog]. */
    val recorder = AuditRecorder(store.auditLog, ids, clock)

    /** First-run setup and current identity. */
    val identity = IdentityService(store, identityRepository, settingsRepository, recorder, ids, clock)

    /** Audited runtime settings. */
    val settings = SettingsService(store, settingsRepository, identity, recorder, clock)

    /** The audited write path every service uses. */
    val writer = AuditedWriter(store, identity, recorder, clock)

    /** Accounts: create, edit, archive, delete, restore and the lists. */
    val accounts = AccountService(store, writer, accountRepository, transactionRepository, ids)

    /** Loans: create, edit, close, reopen, delete, restore and get. */
    val loans = LoanService(writer, loanRepository, ids)

    /** Links a transaction to a loan as an EMI or as the purchase converted into it, and unlinks it. */
    val loanLinks = LoanLinks(writer, transactionRepository, loanRepository)

    /** The loan list and a loan's detail, with progress: reads only. */
    val loanOverview = LoanOverview(store, loanRepository, transactionRepository)

    /** Goals: create, edit, archive, unarchive, delete, restore and get. */
    val goals = GoalService(store, writer, goalRepository, ids)

    /** Links a transaction to a goal as a contribution, and unlinks it. */
    val goalLinks = GoalLinks(store, writer, transactionRepository, goalRepository)

    /** The goal lists and a goal's detail, with progress: reads only. */
    val goalOverview = GoalOverview(store, goalRepository, transactionRepository)

    /** Categories: create, edit, reorder, archive, delete, restore, the picker list and the defaults. */
    val categories = CategoryService(store, writer, categoryRepository, transactionLineRepository, ids)

    /** Tags: create, rename, archive, delete, restore, the lists and the picker list. */
    val tags = TagService(store, writer, tagRepository, transactionLineRepository, ids)

    /** The line rules both transaction services share (one instance, as in `AppServices`). */
    private val transactionLines =
        TransactionLines(writer, transactionLineRepository, categoryRepository, tagRepository, ids, assignableBudgets)

    /** Transactions: create, edit, delete, restore, mark verified and read, with their lines. */
    val transactions =
        TransactionService(
            store,
            writer,
            transactionRepository,
            transactionLines,
            accountRepository,
            ids,
        )

    /** Transfers between two accounts: create and edit, the two legs written together. */
    val transfers =
        TransferService(
            store,
            writer,
            transactionRepository,
            transactionLines,
            accountRepository,
            ids,
        )

    /** First-run setup: the identity and the default categories, in one transaction. */
    val firstRun = FirstRunService(store, identity, categories)

    /** An [IdentityService] over the same fakes whose audit entries go to [log] (to inject failures). */
    fun identityServiceWith(log: AuditLog) =
        IdentityService(store, identityRepository, settingsRepository, AuditRecorder(log, ids, clock), ids, clock)

    /** Performs first-run setup as `Akash` on `Pixel` and returns that identity. */
    suspend fun initialise(): Identity = identity.initialise("Akash", "Pixel")

    /** An [AuditedWriter] over the same fakes whose audit entries go to [log] (to inject failures). */
    fun writerWith(log: AuditLog) = AuditedWriter(store, identity, AuditRecorder(log, ids, clock), clock)
}
