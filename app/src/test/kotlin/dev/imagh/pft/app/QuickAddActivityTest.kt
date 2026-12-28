package dev.imagh.pft.app

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.printToString
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import dev.imagh.pft.app.data.DatabaseStartup
import dev.imagh.pft.app.data.PftDatabase
import dev.imagh.pft.app.data.PreMigrationBackupFailed
import dev.imagh.pft.app.data.QueryWorld
import dev.imagh.pft.app.di.AppContainer
import dev.imagh.pft.app.di.AppStart
import dev.imagh.pft.app.security.AppLock
import dev.imagh.pft.app.security.Availability
import dev.imagh.pft.app.security.DbKeyUnavailable
import dev.imagh.pft.app.security.LockState
import dev.imagh.pft.app.testing.FakeDeviceAuthenticator
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.app.testing.awaitSettled
import dev.imagh.pft.app.testing.closeWhenIdle
import dev.imagh.pft.app.ui.nav.awaitAmountField
import dev.imagh.pft.app.ui.nav.hasAmountField
import dev.imagh.pft.app.ui.nav.rowCount
import dev.imagh.pft.app.ui.nav.tabCount
import dev.imagh.pft.app.ui.nav.typeAmount
import dev.imagh.pft.budget.BudgetCounting
import dev.imagh.pft.budget.BudgetDraft
import dev.imagh.pft.budget.period.BudgetSchedule
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.ledger.account.AccountDraft
import dev.imagh.pft.ledger.account.AccountType
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.ledger.settings.AppSetting
import dev.imagh.pft.ledger.settings.SettingKeys
import dev.imagh.pft.ledger.transaction.LineDraft
import dev.imagh.pft.ledger.transaction.TransactionDraft
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.OccurrenceState
import dev.imagh.pft.recurring.RecurringRuleDraft
import dev.imagh.pft.recurring.RuleKind
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.schedule.Frequency
import dev.imagh.pft.recurring.schedule.RecurrenceSchedule
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowToast
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.coroutines.CoroutineContext

private const val NEEDS_SETUP = "Open Personal Finance Tracker and finish setting up first."
private const val NEEDS_SCREEN_LOCK = "Set a screen lock on this phone to add transactions."

/**
 * Quick add (slice H plan HD17) through the real [QuickAddActivity] over a real in-memory database: the transaction
 * form with the app still locked, nothing else of the app, and no form at all when it cannot be trusted.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h1200dp-xxhdpi", application = QuickAddApplication::class)
class QuickAddActivityTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<QuickAddApplication>()
    private val scenarios = mutableListOf<ActivityScenario<*>>()
    private val owner =
        object : LifecycleOwner {
            override val lifecycle: Lifecycle get() = error("the lock never reads its owner")
        }

    @After
    fun tearDown() {
        scenarios.forEach { it.close() }
        app.database.closeWhenIdle()
    }

    private val kit by lazy { RoomTestKit(app.database) }

    private fun setUpHousehold(): QueryWorld = runBlocking { QueryWorld(kit).start() }

    private fun launchQuickAdd(intent: Intent? = null): ActivityScenario<QuickAddActivity> {
        val scenario =
            if (intent == null) {
                ActivityScenario.launch(QuickAddActivity::class.java)
            } else {
                ActivityScenario.launch<QuickAddActivity>(intent)
            }
        return scenario.also { scenarios += it }
    }

    /** The quick add activity created last. */
    private fun activity(): Activity = app.quickAdds.last()

    private fun awaitText(text: String) =
        awaitMain {
            compose.waitForIdle()
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }

    private fun awaitClosed() =
        awaitMain {
            compose.waitForIdle()
            activity().isFinishing
        }

    private fun count(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().size

    private fun assertNoForm() {
        compose.hasAmountField() shouldBe false
        count("Save") shouldBe 0
    }

    private fun chooseAccount(name: String) {
        compose.onNodeWithContentDescription("Account", substring = true).performClick()
        awaitText(name)
        compose.onNodeWithText(name).performClick()
        compose.waitForIdle()
    }

    private fun type(
        label: String,
        text: String,
    ) = compose.onNodeWithText(label).performTextReplacement(text)

    /** A new form, filled enough to be saved: 250 from SBI. */
    private fun fillForm() {
        compose.awaitAmountField()
        compose.typeAmount("250")
        chooseAccount("SBI")
    }

    private fun tapSave() = compose.onNodeWithText("Save").performClick()

    private fun transactionIds(): List<String> =
        app.database.openHelper.readableDatabase.query("SELECT id FROM ledger_transaction").use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.getString(0)) }
        }

    private fun assertSavedAndClosedOnce() {
        awaitClosed()
        app.database.awaitSettled()
        app.database.rowCount("ledger_transaction") shouldBe 1
        ShadowToast.getTextOfLatestToast() shouldBe "Saved"
        ShadowToast.shownToastCount() shouldBe 1
    }

    private fun expense(
        world: QueryWorld,
        amount: Paise,
        title: String,
    ) = TransactionDraft(
        TransactionType.EXPENSE,
        amount,
        Instant.now().truncatedTo(ChronoUnit.MILLIS),
        world.bank.meta.id,
        title = title,
        lines = listOf(LineDraft(amount = amount, categoryId = null)),
    )

    /** Everything a screen reader could be told, from every window, without object hashes a digit could match. */
    private fun everythingSaid(): String =
        compose
            .onAllNodes(isRoot(), useUnmergedTree = true)
            .printToString(maxDepth = Int.MAX_VALUE)
            .replace(Regex("@[0-9a-f]+"), "")

    @Test
    fun `with the app locked the form is shown, and Save writes once with one audit CREATE, says Saved and closes`() {
        setUpHousehold()
        launchQuickAdd()
        compose.awaitAmountField()
        app.lock.state.value shouldBe LockState.Locked()

        fillForm()
        tapSave()

        assertSavedAndClosedOnce()
        val id = transactionIds().single()
        runBlocking {
            kit.trailOf("ledger_transaction", id).map { it.action } shouldBe listOf(AuditAction.CREATE)
            val saved = checkNotNull(kit.transactions.get(TransactionId(id))).transaction
            saved.amount shouldBe Paise(25_000)
            saved.type shouldBe TransactionType.EXPENSE
        }
    }

    /** Opens the picker of [field], returns all that is said once [shows] is in it, and closes it with [close]. */
    private fun saidInPicker(
        field: String,
        shows: String,
        close: String = "Done",
    ): String {
        compose.onNodeWithContentDescription(field, substring = true).performClick()
        awaitText(shows)
        val said = everythingSaid()
        compose.onNodeWithText(close).performClick()
        compose.waitForIdle()
        return said
    }

    @Test
    fun `no balance, earlier payee or earlier entry is said by the form or its pickers, and no tab leads away`() {
        val world = setUpHousehold()
        runBlocking {
            kit.transactions.create(
                expense(world, Paise(432_109), "Zebra Grocers"),
            )
            // A MANUAL budget, so the form offers the budget picker.
            kit.budgets.create(
                BudgetDraft(
                    "Goa trip",
                    BudgetSchedule(PeriodType.MONTHLY, LocalDate.now().withDayOfMonth(1)),
                    Paise(8_765_400),
                    BudgetCounting.Manual,
                ),
            )
        }
        launchQuickAdd()
        compose.awaitAmountField()
        val said = mutableListOf(everythingSaid())
        type("Title (optional)", "Zeb")
        compose.waitForIdle()
        said += everythingSaid()

        compose.onNodeWithContentDescription("Account", substring = true).performClick()
        awaitText("SBI")
        val picker = everythingSaid()
        picker shouldContain "HDFC Card"
        said += picker
        compose.onNodeWithText("SBI").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Category", substring = true).performClick()
        awaitText("Groceries")
        said += everythingSaid()
        compose.onNodeWithText("Groceries").performClick()
        compose.waitForIdle()
        said += saidInPicker("Tags", shows = "Gift")
        said += saidInPicker("Budgets", shows = "Goa trip")
        compose.onNodeWithText("Transfer").performClick()
        compose.waitForIdle()
        said += saidInPicker("To account", shows = "HDFC Card", close = "HDFC Card")

        app.database.awaitSettled()
        // HDFC opened at 10,000.00 and has spent 4,321.09; the budget's limit is 87,654.00.
        for (secret in listOf("Zebra Grocers", "4,321", "432109", "10,000", "5,678", "87,654", "8765400")) {
            said.forEach { it shouldNotContain secret }
        }
        compose.tabCount() shouldBe 0
    }

    @Test
    fun `accounts are offered and shown by name alone, never with type, issuer or masked digits`() {
        setUpHousehold()
        runBlocking {
            kit.accounts.create(AccountDraft("Rainy day", AccountType.CREDIT_CARD, Paise(0), "9876", "Kotak"))
        }
        launchQuickAdd()
        compose.awaitAmountField()

        val said = mutableListOf(saidInPicker("Account", shows = "Rainy day", close = "Rainy day"))
        said += everythingSaid()
        compose.onNodeWithText("Transfer").performClick()
        compose.waitForIdle()
        said += saidInPicker("From account", shows = "Rainy day", close = "SBI")
        said += saidInPicker("To account", shows = "Rainy day", close = "Rainy day")
        said += everythingSaid()

        for (detail in listOf("Credit card", "Kotak", "9876", "\u2022\u2022")) {
            said.forEach { it shouldNotContain detail }
        }
    }

    @Test
    fun `opening it over an app still unlocked in the background locks it before catch-up can run`() {
        val world = setUpHousehold()
        val start = runBlocking { app.container.open() }
        val lock = app.lock
        lock.onStart(owner)
        lock.beginAuth() shouldBe true
        lock.authSucceeded()
        app.settle()
        val today = LocalDate.now()
        val rule = runBlocking { kit.recurring.create(dailyRule(world, today), today) }

        fun rows() = runBlocking { kit.occurrenceRepository.forRule(rule.meta.id).map { it.dueDate to it.state } }
        lock.onStop(owner)
        // What ProcessLifecycleOwner does: it dispatches the process's start once an activity has started.
        app.onActivityStarted = { lock.onStart(owner) }

        launchQuickAdd()
        compose.awaitAmountField()
        app.settle()
        app.database.awaitSettled()

        lock.state.value shouldBe LockState.Locked()
        rows() shouldBe emptyList()
        // The counter ticks only when a run writes something.
        val runs = (start as AppStart.Ready).catchUpRuns
        runs.value shouldBe 0

        // The rule was due all along: an unlock writes it.
        lock.beginAuth() shouldBe true
        lock.authSucceeded()
        app.settle()
        rows() shouldBe listOf(today to OccurrenceState.PENDING)
        runs.value shouldBe 1
    }

    private fun dailyRule(
        world: QueryWorld,
        today: LocalDate,
    ) = RecurringRuleDraft(
        name = "Rent",
        kind = RuleKind.RECURRING,
        type = TransactionType.EXPENSE,
        amount = Paise(1_500_000),
        accountId = world.bank.meta.id,
        toAccountId = null,
        categoryId = world.groceries.meta.id,
        tagIds = emptySet(),
        schedule = RecurrenceSchedule(Frequency.DAILY, 1, today, null, null),
        mode = RuleMode.CONFIRM,
    )

    @Test
    fun `before first-run setup there is no form, only what to do and Close`() {
        launchQuickAdd()

        awaitText(NEEDS_SETUP)

        assertNoForm()
        compose.onNodeWithText("Close").performClick()
        awaitClosed()
    }

    @Test
    fun `with no screen lock on the phone there is no form`() {
        setUpHousehold()
        app.authenticator.deviceAvailability = Availability.UNAVAILABLE

        launchQuickAdd()

        awaitText(NEEDS_SCREEN_LOCK)
        assertNoForm()
        app.lock.state.value shouldBe LockState.Unavailable
        compose.onNodeWithText("Close").performClick()
        awaitClosed()
    }

    @Test
    fun `a screen lock removed while quick add was in the background takes the form away`() {
        setUpHousehold()
        val scenario = launchQuickAdd()
        compose.awaitAmountField()

        scenario.moveToState(Lifecycle.State.CREATED)
        app.authenticator.deviceAvailability = Availability.UNAVAILABLE
        scenario.moveToState(Lifecycle.State.RESUMED)

        awaitText(NEEDS_SCREEN_LOCK)
        assertNoForm()
    }

    @Test
    fun `with no database key there is no form, and no second open is tried`() {
        app.keyUnavailable = true

        val scenario = launchQuickAdd()
        awaitText("Code: KEK_MISSING")
        assertNoForm()

        scenario.recreate()
        awaitText("Code: KEK_MISSING")
        scenario.close()
        launchQuickAdd()
        awaitText("Code: KEK_MISSING")

        app.opens.get() shouldBe 1
    }

    @Test
    fun `after a failed start there is no form, each start of it returns, and no second open is tried`() {
        app.openFailure = PreMigrationBackupFailed("IOException")

        val scenario = launchQuickAdd()
        awaitText("Code: BACKUP_FAILED")
        assertNoForm()

        // Every start locks the app, here one that never got a lock.
        scenario.recreate()
        awaitText("Code: BACKUP_FAILED")
        scenario.close()
        launchQuickAdd()
        awaitText("Code: BACKUP_FAILED")
        assertNoForm()

        app.opens.get() shouldBe 1
        app.locks.size shouldBe 0
    }

    @Test
    fun `with an inconsistent stored identity there is no form`() {
        setUpHousehold()
        runBlocking {
            val start = app.container.open() as AppStart.Ready
            val at = Instant.now().truncatedTo(ChronoUnit.MILLIS)
            start.services.settingsRepository.put(AppSetting(SettingKeys.CURRENT_DEVICE_ID, "no-such-device", at))
        }

        launchQuickAdd()
        awaitText("Code: IDENTITY_CORRUPT")

        assertNoForm()
    }

    @Test
    fun `the app and quick add share one open and one lock`() {
        setUpHousehold()
        app.authenticator.result = null
        val main = ActivityScenario.launch(MainActivity::class.java).also { scenarios += it }
        awaitText("App locked")
        main.moveToState(Lifecycle.State.CREATED)

        launchQuickAdd()
        compose.awaitAmountField()

        app.opens.get() shouldBe 1
        app.locks.size shouldBe 1
    }

    @Test
    fun `nothing is read from the intent that started it`() {
        val world = setUpHousehold()
        val existing =
            runBlocking {
                kit.transactions.create(expense(world, Paise(100_000), "Lunch"))
            }.transaction.meta.id.value
        val hostile =
            Intent(app, QuickAddActivity::class.java)
                .setData(Uri.parse("pft://transactions/edit?id=$existing&type=TRANSFER&split=true"))
                .putExtra("id", existing)
                .putExtra("type", "TRANSFER")
                .putExtra("split", "true")

        launchQuickAdd(hostile)
        compose.awaitAmountField()

        count("New entry") shouldBe 1
        count("Lunch") shouldBe 0
        compose.onAllNodesWithContentDescription("From", substring = true).fetchSemanticsNodes().size shouldBe 0
        count("Split into items") shouldBe 1
        fillForm()
        tapSave()
        awaitClosed()
        app.database.awaitSettled()
        app.database.rowCount("ledger_transaction") shouldBe 2
    }

    @Test
    fun `Save tapped twice with no frame between writes one transaction`() {
        setUpHousehold()
        launchQuickAdd()
        fillForm()
        val click = compose.onNodeWithText("Save").fetchSemanticsNode().config[SemanticsActions.OnClick]

        compose.runOnUiThread {
            checkNotNull(click.action)()
            checkNotNull(click.action)()
        }

        assertSavedAndClosedOnce()
    }

    @Test
    fun `recreating the activity keeps the draft, and Save then writes it once`() {
        setUpHousehold()
        val scenario = launchQuickAdd()
        fillForm()
        type("Title (optional)", "Chai")
        compose.waitForIdle()

        scenario.recreate()

        compose.awaitAmountField()
        awaitText("Chai")
        tapSave()
        assertSavedAndClosedOnce()
        val saved = runBlocking { checkNotNull(kit.transactions.get(TransactionId(transactionIds().single()))) }
        saved.transaction.amount shouldBe Paise(25_000)
        saved.transaction.title shouldBe "Chai"
    }

    @Test
    fun `a save still being written when the activity is recreated writes once, says Saved and closes`() {
        setUpHousehold()
        val scenario = launchQuickAdd()
        fillForm()
        // Another writer holds the database, so the save cannot finish before the activity is gone.
        val held = CountDownLatch(1)
        val release = CountDownLatch(1)
        val writer =
            thread {
                app.database.runInTransaction {
                    held.countDown()
                    release.await(10, TimeUnit.SECONDS)
                }
            }
        held.await(10, TimeUnit.SECONDS) shouldBe true

        tapSave()
        scenario.recreate()
        app.quickAdds.size shouldBe 2
        ShadowToast.shownToastCount() shouldBe 0
        release.countDown()
        writer.join(10_000)

        assertSavedAndClosedOnce()
    }

    @Test
    fun `Back closes it and saves nothing, from the header and from the system`() {
        setUpHousehold()
        launchQuickAdd()
        compose.awaitAmountField()

        compose.onNodeWithContentDescription("Back").performClick()
        awaitClosed()

        launchQuickAdd()
        compose.awaitAmountField()
        activity().isFinishing shouldBe false
        compose.runOnUiThread { (activity() as QuickAddActivity).onBackPressedDispatcher.onBackPressed() }
        awaitClosed()
        app.database.rowCount("ledger_transaction") shouldBe 0
    }

    @Test
    fun `its window is secure and does not show over the phone's lock screen`() {
        setUpHousehold()
        launchQuickAdd()
        compose.awaitAmountField()

        val flags = activity().window.attributes.flags
        flags and WindowManager.LayoutParams.FLAG_SECURE shouldBe WindowManager.LayoutParams.FLAG_SECURE
        @Suppress("DEPRECATION")
        val showWhenLocked = WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
        flags and showWhenLocked shouldBe 0
        // The calls an activity makes at run time leave no window flag; the shadow records them.
        shadowOf(activity()).showWhenLocked shouldBe false
        shadowOf(activity()).turnScreenOn shouldBe false
    }
}

/**
 * The app over an in-memory database for quick add: it counts opens, keeps the lock the container builds, records
 * the container's coroutines and the quick add activities, and can stand in for the process's foreground signal.
 */
class QuickAddApplication : PftApplication() {
    val database: PftDatabase by lazy { TestDatabase.create() }

    override val authenticator = FakeDeviceAuthenticator()

    /** Set before [container] is first used: the open then finds no database key. */
    var keyUnavailable = false

    /** Set before [container] is first used: the open then throws this. */
    var openFailure: Exception? = null

    /** How many times the database was opened. */
    val opens = AtomicInteger()

    /** Every lock the container built. */
    val locks = mutableListOf<AppLock>()

    /** The process's lock. */
    val lock: AppLock get() = locks.single()

    /** The quick add activities created, oldest first. */
    val quickAdds = mutableListOf<QuickAddActivity>()

    /** Run when any activity has started, after its own `onStart`, as the process lifecycle is told. */
    var onActivityStarted: () -> Unit = {}

    private val jobs = ConcurrentHashMap.newKeySet<Job>()
    private val recording =
        object : CoroutineDispatcher() {
            override fun dispatch(
                context: CoroutineContext,
                block: Runnable,
            ) {
                context[Job]?.let(jobs::add)
                Dispatchers.IO.dispatch(context, block)
            }
        }

    /** Waits for every coroutine the container has been given. */
    fun settle() = runBlocking { withTimeout(10_000) { jobs.toList().joinAll() } }

    override val container: AppContainer by lazy {
        AppContainer(
            openDatabase = {
                opens.incrementAndGet()
                openFailure?.let { throw it }
                if (keyUnavailable) {
                    DatabaseStartup.KeyUnavailable(DbKeyUnavailable.Reason.KEK_MISSING)
                } else {
                    DatabaseStartup.Ready(database)
                }
            },
            io = recording,
            attachLock = { locks += it },
            availability = { authenticator.deviceAvailability },
        )
    }

    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(
            object : ActivityLifecycleCallbacks {
                override fun onActivityCreated(
                    activity: Activity,
                    savedInstanceState: Bundle?,
                ) {
                    if (activity is QuickAddActivity) quickAdds += activity
                }

                override fun onActivityPostStarted(activity: Activity) = this@QuickAddApplication.onActivityStarted()

                override fun onActivityStarted(activity: Activity) = Unit

                override fun onActivityResumed(activity: Activity) = Unit

                override fun onActivityPaused(activity: Activity) = Unit

                override fun onActivityStopped(activity: Activity) = Unit

                override fun onActivitySaveInstanceState(
                    activity: Activity,
                    outState: Bundle,
                ) = Unit

                override fun onActivityDestroyed(activity: Activity) = Unit
            },
        )
    }
}
