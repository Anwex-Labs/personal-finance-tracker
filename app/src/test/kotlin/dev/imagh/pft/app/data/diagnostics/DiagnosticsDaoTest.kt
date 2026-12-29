package dev.imagh.pft.app.data.diagnostics

import dev.imagh.pft.app.data.PftDatabase
import dev.imagh.pft.app.data.QueryWorld
import dev.imagh.pft.app.data.identity.DeviceEntity
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.runSuspending
import dev.imagh.pft.budget.BudgetDraft
import dev.imagh.pft.budget.period.BudgetSchedule
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.ledger.account.AccountDraft
import dev.imagh.pft.ledger.account.AccountType
import dev.imagh.pft.ledger.category.CategoryColour
import dev.imagh.pft.ledger.category.CategoryDraft
import dev.imagh.pft.ledger.category.CategoryKind
import dev.imagh.pft.ledger.goal.GoalDraft
import dev.imagh.pft.ledger.loan.LoanDraft
import dev.imagh.pft.ledger.transaction.TransactionDraft
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.RecurringRule
import dev.imagh.pft.recurring.RecurringRuleDraft
import dev.imagh.pft.recurring.RuleKind
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.schedule.Frequency
import dev.imagh.pft.recurring.schedule.RecurrenceSchedule
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotBeBlank
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.Instant
import java.time.LocalDate

/**
 * The counts behind the diagnostics screen (slice H H2b, plan HD10) over a real in-memory database, seeded through
 * the production services. Every kind of record has a **different** number of live rows, so a sub-select that reads
 * the wrong table is seen, and every kind that can be removed has a removed row, so a missing filter is seen.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DiagnosticsDaoTest {
    private val database = TestDatabase.create()
    private val kit = RoomTestKit(database)
    private val world = QueryWorld(kit)
    private val today = LocalDate.of(2026, 12, 8)
    private val at = Instant.parse("2026-12-08T06:30:00Z")

    @After
    fun closeDatabase() = database.close()

    private fun rows(sql: String): Int =
        database.openHelper.readableDatabase.query(sql).use {
            it.moveToFirst()
            it.getInt(0)
        }

    private suspend fun rule(start: LocalDate): RecurringRule =
        kit.recurring.create(
            RecurringRuleDraft(
                name = "Rent",
                kind = RuleKind.RECURRING,
                type = TransactionType.EXPENSE,
                amount = Paise(AMOUNT),
                accountId = world.bank.meta.id,
                toAccountId = null,
                categoryId = world.groceries.meta.id,
                tagIds = emptySet(),
                schedule = RecurrenceSchedule(Frequency.DAILY, 1, start, null, null),
                mode = RuleMode.CONFIRM,
            ),
            today,
        )

    /** One device, three accounts, five categories and tags up to seven; one removed row of each. */
    private suspend fun seedReferences() {
        world.start()
        database.identityDao().insertDevice(DeviceEntity("device-2", world.userId(), "Second"))
        kit.accounts.delete(
            kit.accounts
                .create(AccountDraft("Old", AccountType.CASH, Paise(0)))
                .meta.id,
        )
        kit.categories.delete(
            kit.categories
                .create(null, CategoryKind.EXPENSE, CategoryDraft("Old", CategoryColour.SLATE))
                .meta.id,
        )
        (1..MORE_TAGS).forEach { kit.tags.create("Tag $it") }
        kit.tags.delete(
            kit.tags
                .create("Old")
                .meta.id,
        )
    }

    /**
     * Twelve live transactions with thirteen live lines (one has two items), eleven deleted ones (whose lines stay
     * in the table, undeleted) and one item removed by an edit.
     */
    private suspend fun seedTransactions() {
        world.spend(at, world.item(AMOUNT, world.groceries), world.item(AMOUNT, world.dining))
        val edited = world.spend(at, world.item(AMOUNT, world.groceries), world.item(AMOUNT, world.dining))
        kit.transactions.edit(
            edited.transaction.meta.id,
            TransactionDraft(
                TransactionType.EXPENSE,
                Paise(AMOUNT),
                at,
                world.bank.meta.id,
                lines = listOf(world.item(AMOUNT, world.groceries)),
            ),
        )
        repeat(SINGLE_TRANSACTIONS) { world.spend(at, world.item(AMOUNT, world.groceries)) }
        repeat(DELETED_TRANSACTIONS) {
            kit.transactions.delete(
                world
                    .spend(at, world.item(AMOUNT, world.groceries))
                    .transaction.meta.id,
            )
        }
    }

    /**
     * Four live rules with six live dates, plus a deleted rule whose date stays in the table and one date removed
     * by a direct write (no service removes a date, but the column exists and is filtered).
     */
    private suspend fun seedRecurring() {
        val oldest = rule(today.minusDays(2))
        rule(today.minusDays(1))
        rule(today)
        rule(today)
        val removed = rule(today)
        kit.recurringCatchUp.catchUp(today, RoomTestKit.ZONE)
        kit.recurring.delete(removed.meta.id)
        database.openHelper.writableDatabase.execSQL(
            "UPDATE recurring_occurrence SET deleted_at = 1 WHERE rule_id = ? AND due_date = ?",
            arrayOf<Any>(oldest.meta.id.value, today.toString()),
        )
    }

    private suspend fun seedPlans() {
        repeat(LIVE_BUDGETS + 1) {
            val budget =
                kit.budgets.create(
                    BudgetDraft("Budget $it", BudgetSchedule(PeriodType.MONTHLY, today), Paise(AMOUNT)),
                )
            if (it == 0) kit.budgets.delete(budget.meta.id)
        }
        repeat(LIVE_LOANS + 1) {
            val loan = kit.loans.create(LoanDraft("Lender $it", emiAmount = Paise(AMOUNT), firstEmiDate = today))
            if (it == 0) kit.loans.delete(loan.meta.id)
        }
        repeat(LIVE_GOALS + 1) {
            val goal = kit.goals.create(GoalDraft("Goal $it", Paise(AMOUNT)))
            if (it == 0) kit.goals.delete(goal.meta.id)
        }
    }

    @Test
    fun `every count is the number of live rows and deleted transactions are counted apart`() =
        runSuspending {
            seedReferences()
            seedTransactions()
            seedRecurring()
            seedPlans()

            database.diagnosticsDao().counts() shouldBe
                DiagnosticsCounts(
                    accounts = 3,
                    categories = 5,
                    tags = 7,
                    transactions = 12,
                    deletedTransactions = DELETED_TRANSACTIONS,
                    transactionLines = 13,
                    budgets = LIVE_BUDGETS,
                    recurringRules = 4,
                    recurringDates = 6,
                    loans = LIVE_LOANS,
                    goals = LIVE_GOALS,
                    // Counted by an independent statement: how many entries an action writes is not this test's claim.
                    auditEntries = rows("SELECT COUNT(*) FROM audit_entry"),
                    users = 1,
                    devices = 2,
                )
        }

    @Test
    fun `an empty database gives all zeros`() =
        runSuspending {
            database.diagnosticsDao().counts() shouldBe
                DiagnosticsCounts(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0)
        }

    @Test
    fun `the SQLite version is the one the open database reports and is not blank`() =
        runSuspending {
            val version = database.diagnosticsDao().sqliteVersion()

            version.shouldNotBeBlank()
            version shouldBe
                database.openHelper.readableDatabase.query("SELECT sqlite_version()").use {
                    it.moveToFirst()
                    it.getString(0)
                }
        }

    @Test
    fun `registering the DAO keeps the version 11 identity hash in the schema JSON`() {
        // The identity hash Room wrote when version 11 was added (PFT-G2); a DAO has no table, so it must not move.
        val schema = File("schemas/${PftDatabase::class.java.name}/11.json").readText()

        schema.substringAfter("\"identityHash\": \"").substringBefore('"') shouldBe "b228fbab6a78b0d28f5aad4a1572b24e"
    }

    private fun QueryWorld.userId(): String =
        kit.database.openHelper.readableDatabase.query("SELECT id FROM user_profile").use {
            it.moveToFirst()
            it.getString(0)
        }

    private companion object {
        const val AMOUNT = 10_000L
        const val MORE_TAGS = 5
        const val SINGLE_TRANSACTIONS = 10
        const val DELETED_TRANSACTIONS = 11
        const val LIVE_BUDGETS = 8
        const val LIVE_LOANS = 9
        const val LIVE_GOALS = 10
    }
}
