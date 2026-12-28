package dev.imagh.pft.app.ui.nav

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import dev.imagh.pft.app.data.PftDatabase
import dev.imagh.pft.app.data.QueryWorld
import dev.imagh.pft.app.data.common.EpochMillis
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.app.testing.closeWhenIdle
import dev.imagh.pft.app.testing.testAppLock
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.common.HeaderTags
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.goal.Goal
import dev.imagh.pft.ledger.goal.GoalDraft
import dev.imagh.pft.money.Paise
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Clock
import java.time.Instant
import java.time.LocalDate

/**
 * The goal form end to end (slice G5b, plan GD2, GD12, GD13): real in-memory Room, the real navigation host and the
 * real goal services. It asserts what is stored, what is on screen and what a screen reader is given. "Today" is
 * 8 Dec 2026 in Kolkata. These tests reach the edit form by its route; the detail's Edit, the
 * way a user gets there, is in `GoalDetailFlowTest`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h1400dp-xxhdpi")
class GoalEditFlowTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val database: PftDatabase = TestDatabase.create()
    private val kit = RoomTestKit(database)
    private val world = QueryWorld(kit)
    private val now = Clock.fixed(Instant.parse("2026-12-08T04:30:00Z"), RoomTestKit.ZONE)
    private var navController: NavHostController? = null
    private var density = 1f

    private val hint = "Money already set aside before you started tracking"
    private val dateLabel = "Target date (optional)"

    @After
    fun closeDatabase() = database.closeWhenIdle()

    private fun <T> blocking(block: suspend () -> T): T = runBlocking { block() }

    private fun goal(
        name: String,
        target: Long = 60_000,
        saved: Long = 0,
        by: LocalDate? = null,
    ): Goal = blocking { kit.goals.create(GoalDraft(name, Paise(target * 100), by, Paise(saved * 100))) }

    private fun stored(): List<Goal> = blocking { kit.goalRepository.allLive() }

    private fun trail(goal: Goal) = blocking { kit.trailOf("goal", goal.meta.id.value) }.map { it.action }

    private fun show() {
        compose.setContent {
            val controller = rememberNavController()
            navController = controller
            density = androidx.compose.ui.platform.LocalDensity.current.density
            PftTheme(ThemePrefs(dynamicColor = false)) {
                PftNavHost(
                    AppServices(database, EpochMillis.clock(), kit.auditLog),
                    hasIdentity = true,
                    lock = testAppLock(),
                    navController = controller,
                    clock = { now },
                    catchUpRuns = MutableStateFlow(0),
                )
            }
        }
        awaitMain {
            compose.waitForIdle()
            compose.tabCount() == TAB_ORDER.size
        }
    }

    private fun has(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    private fun awaitText(text: String) =
        awaitMain {
            compose.waitForIdle()
            has(text)
        }

    private fun hasDescription(description: String) =
        compose.onAllNodesWithContentDescription(description).fetchSemanticsNodes().isNotEmpty()

    private fun openGoals(subtitle: String) {
        compose.openMore()
        compose.onNodeWithText("Goals").performClick()
        awaitText(subtitle)
    }

    private fun route() = navController!!.currentDestination?.route

    private fun awaitList() =
        awaitMain {
            compose.waitForIdle()
            route() == Routes.GOALS
        }

    /** The add button, then the empty form. */
    private fun openNewForm() {
        compose.onNodeWithContentDescription("Add goal").performClick()
        awaitText("New goal")
    }

    /** Opens the edit form by its route (the goal detail that will lead there arrives later), and waits for it. */
    private fun openEdit(id: String) {
        compose.runOnUiThread { navController!!.navigate("goals/edit?id=$id") }
        awaitText("Edit goal")
    }

    private fun field(label: String) = compose.onNode(hasSetTextAction() and hasText(label))

    private fun type(
        label: String,
        text: String,
    ) = field(label).performTextReplacement(text)

    private fun SemanticsNode.texts(): List<String> =
        config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }

    private fun textsOf(label: String): List<String> = field(label).fetchSemanticsNode().texts()

    private fun typed(label: String): String =
        field(label).fetchSemanticsNode().config[SemanticsProperties.EditableText].text

    private fun hasError(label: String): Boolean =
        field(label).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Error) != null

    private fun save() = compose.onNodeWithText("Save").performClick()

    private fun dateField(value: String) = compose.onNodeWithContentDescription("$dateLabel, $value")

    /** Opens the date dialog from the field showing [value], steps [monthsAhead] months and picks [day]. */
    private fun pickDate(
        value: String,
        monthsAhead: Int,
        day: String,
    ) {
        dateField(value).performClick()
        awaitText("OK")
        repeat(monthsAhead) { compose.onNodeWithContentDescription("Change to next month").performClick() }
        compose.onNodeWithText(day).performClick()
        compose.onNodeWithText("OK").performClick()
        compose.waitForIdle()
    }

    @Test
    fun `from the add button a goal is created with every field and listed with what is already saved`() {
        blocking { world.start() }
        show()
        openGoals("None yet")
        openNewForm()

        type("Name", "Emergency fund")
        type("Target amount", "1,00,000")
        pickDate("Not set", monthsAhead = 3, day = "Wednesday, March 31, 2027")
        type("Already saved (optional)", "40000")
        save()

        awaitList()
        awaitText("1 active")
        compose.onNodeWithText("₹40,000.00 of ₹1,00,000.00 · by Mar 2027").assertIsDisplayed()
        compose.onNodeWithText("40%").assertIsDisplayed()
        val goal = stored().single()
        goal.name shouldBe "Emergency fund"
        goal.targetAmount shouldBe Paise(1_00_000_00)
        goal.targetDate shouldBe LocalDate.of(2027, 3, 31)
        goal.savedBeforeTracking shouldBe Paise(40_000_00)
        trail(goal) shouldBe listOf(AuditAction.CREATE)
    }

    @Test
    fun `the empty state's Add goal opens an empty form, and Back leaves without writing`() {
        blocking { world.start() }
        show()
        openGoals("None yet")

        compose.onNodeWithText("Add goal").performClick()
        awaitText("New goal")

        typed("Name") shouldBe ""
        typed("Target amount") shouldBe ""
        typed("Already saved (optional)") shouldBe ""
        dateField("Not set").assertIsDisplayed()
        hasDescription("Clear target date") shouldBe false
        textsOf("Already saved (optional)").count { it == hint } shouldBe 1

        compose.onNodeWithContentDescription("Back").performClick()
        awaitList()
        awaitText("No goals yet")
        stored() shouldBe emptyList()
    }

    @Test
    fun `a blank already saved amount saves zero and no target date saves none`() {
        blocking { world.start() }
        show()
        openGoals("None yet")
        openNewForm()

        type("Name", "Goa trip")
        type("Target amount", "60000")
        save()

        awaitList()
        awaitText("₹0.00 of ₹60,000.00")
        val goal = stored().single()
        goal.savedBeforeTracking shouldBe Paise.ZERO
        goal.targetDate shouldBe null
    }

    @Test
    fun `a name another goal has is refused under the name field and nothing is written`() {
        blocking { world.start() }
        val trip = goal("Goa trip")
        show()
        openGoals("1 active")
        openNewForm()

        type("Name", "goa TRIP")
        type("Target amount", "5000")
        save()

        awaitText("Already in use")
        textsOf("Name").count { it == "Already in use" } shouldBe 1
        hasError("Name") shouldBe true
        hasError("Target amount") shouldBe false
        route() shouldBe Routes.GOAL_EDIT
        stored().map { it.meta.id } shouldBe listOf(trip.meta.id)
    }

    @Test
    fun `a target of zero or past the largest amount is refused under the target field`() {
        blocking { world.start() }
        show()
        openGoals("None yet")
        openNewForm()
        type("Name", "Goa trip")

        for (target in listOf("0", "1,00,00,00,00,001")) {
            type("Target amount", target)
            // Editing cleared the previous round's error, so the next one is this value's own.
            hasError("Target amount") shouldBe false
            save()

            textsOf("Target amount").count { it == "Enter a valid amount" } shouldBe 1
            hasError("Target amount") shouldBe true
            hasError("Name") shouldBe false
            route() shouldBe Routes.GOAL_EDIT
        }
        stored() shouldBe emptyList()
    }

    @Test
    fun `an unreadable already saved amount shows its error in place of the hint`() {
        blocking { world.start() }
        show()
        openGoals("None yet")
        openNewForm()
        type("Name", "Goa trip")
        type("Target amount", "5000")

        type("Already saved (optional)", "lots")
        save()

        textsOf("Already saved (optional)").count { it == "Enter a valid amount" } shouldBe 1
        has(hint) shouldBe false
        stored() shouldBe emptyList()
    }

    @Test
    fun `the date dialog left without a day keeps no date`() {
        blocking { world.start() }
        show()
        openGoals("None yet")
        openNewForm()

        dateField("Not set").performClick()
        awaitText("OK")
        compose.onNodeWithText("OK").performClick()
        compose.waitForIdle()
        dateField("Not set").assertIsDisplayed()

        dateField("Not set").performClick()
        awaitText("Cancel")
        compose.onNodeWithText("Cancel").performClick()
        compose.waitForIdle()
        dateField("Not set").assertIsDisplayed()
    }

    @Test
    fun `the target date field is one button and a picked date can be cleared by a named 48dp button`() {
        blocking { world.start() }
        show()
        openGoals("None yet")
        openNewForm()

        // The label and the value are spoken by the one button, not read again as text.
        compose.onAllNodes(hasText(dateLabel)).fetchSemanticsNodes().size shouldBe 0
        compose
            .onAllNodes(hasContentDescription(dateLabel, substring = true) and hasClickAction())
            .fetchSemanticsNodes()
            .size shouldBe 1

        pickDate("Not set", monthsAhead = 0, day = "Thursday, December 31, 2026")
        dateField("Dec 31, 2026").assertIsDisplayed()
        val clear = compose.onNodeWithContentDescription("Clear target date")
        val bounds = clear.fetchSemanticsNode().touchBoundsInRoot
        assertTrue("clear is ${bounds.width} x ${bounds.height} px", bounds.width >= 48 * density)
        assertTrue("clear is ${bounds.width} x ${bounds.height} px", bounds.height >= 48 * density)
        clear.performClick()
        compose.waitForIdle()

        dateField("Not set").assertIsDisplayed()
        hasDescription("Clear target date") shouldBe false
    }

    @Test
    fun `an edit opens with every field, and changing the target alone writes one update`() {
        blocking { world.start() }
        val fund = goal("Emergency fund", target = 100_000, saved = 40_000, by = LocalDate.of(2027, 3, 31))
        show()
        openGoals("1 active")
        openEdit(fund.meta.id.value)

        typed("Name") shouldBe "Emergency fund"
        typed("Target amount") shouldBe "1,00,000.00"
        typed("Already saved (optional)") shouldBe "40,000.00"
        dateField("Mar 31, 2027").assertIsDisplayed()

        type("Target amount", "1,50,000")
        save()

        awaitList()
        awaitText("₹40,000.00 of ₹1,50,000.00 · by Mar 2027")
        val after = stored().single()
        after.targetAmount shouldBe Paise(1_50_000_00)
        after.name shouldBe "Emergency fund"
        after.targetDate shouldBe LocalDate.of(2027, 3, 31)
        after.savedBeforeTracking shouldBe Paise(40_000_00)
        trail(fund) shouldBe listOf(AuditAction.CREATE, AuditAction.UPDATE)
    }

    @Test
    fun `an edit can change the name and the saved amount and clear the date`() {
        blocking { world.start() }
        val fund = goal("Emergency fund", target = 100_000, saved = 40_000, by = LocalDate.of(2027, 3, 31))
        show()
        openGoals("1 active")
        openEdit(fund.meta.id.value)

        type("Name", "Rainy day")
        type("Already saved (optional)", "")
        compose.onNodeWithContentDescription("Clear target date").performClick()
        save()

        awaitList()
        awaitText("₹0.00 of ₹1,00,000.00")
        compose.onNodeWithText("Rainy day").assertIsDisplayed()
        has("Emergency fund") shouldBe false
        val after = stored().single()
        after.name shouldBe "Rainy day"
        after.targetDate shouldBe null
        after.savedBeforeTracking shouldBe Paise.ZERO
        trail(fund) shouldBe listOf(AuditAction.CREATE, AuditAction.UPDATE)
    }

    @Test
    fun `an unknown id leaves the form and the list says the goal no longer exists, once`() {
        blocking { world.start() }
        goal("Goa trip")
        show()
        openGoals("1 active")

        compose.runOnUiThread { navController!!.navigate("goals/edit?id=no-such-goal") }

        awaitText("That goal no longer exists")
        route() shouldBe Routes.GOALS
        // The snackbar times out, and only then is the flag cleared: coming back to the list says nothing.
        compose.mainClock.advanceTimeBy(SNACKBAR_GONE_MILLIS)
        awaitMain {
            compose.waitForIdle()
            !has("That goal no longer exists")
        }
        openNewForm()
        compose.onNodeWithContentDescription("Back").performClick()
        awaitList()
        awaitText("1 active")
        compose.mainClock.advanceTimeBy(SHOW_MILLIS)
        compose.waitForIdle()
        has("That goal no longer exists") shouldBe false
    }

    @Test
    @Config(qualifiers = "w393dp-h600dp-xxhdpi", fontScale = 2f)
    fun `at large text on a short screen the last row can be scrolled clear of the add button`() {
        blocking { world.start() }
        for (name in listOf("Bike", "Camera", "Fridge", "Laptop", "Piano")) goal(name)
        val old = goal("Old goal")
        blocking { kit.goals.archive(old.meta.id) }
        show()
        // By its route: on a screen this short More's "Goals" row is below the fold.
        compose.runOnUiThread { navController!!.navigate(Routes.GOALS) }
        awaitText("5 active")

        repeat(SCROLLS) {
            compose.onNodeWithTag(HeaderTags.LIST).performSemanticsAction(SemanticsActions.ScrollBy) { scroll ->
                scroll(0f, SCROLL_PX)
            }
            compose.waitForIdle()
        }

        val last = compose.onNodeWithText("Archived (1)").fetchSemanticsNode().boundsInRoot
        val add = compose.onNodeWithContentDescription("Add goal").fetchSemanticsNode().touchBoundsInRoot
        assertTrue("the last row ends at ${last.bottom}, the button starts at ${add.top}", last.bottom <= add.top)
        assertTrue("the last row is not on screen", last.height > 0f)
    }

    private companion object {
        const val SNACKBAR_GONE_MILLIS = 11_000L
        const val SHOW_MILLIS = 1_000L
        const val SCROLLS = 4
        const val SCROLL_PX = 4_000f
    }
}
