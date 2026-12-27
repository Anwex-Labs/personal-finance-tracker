package dev.imagh.pft.app.ui.goals

import android.content.Context
import android.provider.Settings
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.core.app.ApplicationProvider
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.common.HeaderTags
import dev.imagh.pft.app.ui.common.ProgressMeterTags
import dev.imagh.pft.app.ui.goals.GoalFixtures.detailRead
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.app.ui.transactions.HistoryFixtures
import dev.imagh.pft.ledger.audit.AuditAction
import io.kotest.matchers.shouldBe
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/**
 * The goal detail drawn from a state (slice G5c, plan GD12, GD13): the header, the overflow, the bottom bar, touch
 * targets and the reached motion, which the flow tests cannot drive through the motion setting. What real goals show
 * is in `GoalDetailFlowTest`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xxhdpi")
class GoalDetailScreenTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val done = mutableListOf<String>()
    private var density = 1f
    private var state by mutableStateOf(GoalDetailUiState())
    private var shown by mutableStateOf(true)

    private val actions =
        GoalDetailActions(
            onBack = { done += "back" },
            onEdit = { done += "edit" },
            onOpenTransaction = { done += "open $it" },
            onAction = { done += it.toString() },
        )

    private fun loaded(
        read: GoalDetailRead? = detailRead(),
        working: Boolean = false,
    ) = GoalDetailUiState(loaded = true, today = LocalDate.of(2026, 12, 8), read = read, working = working)

    private val reached =
        detailRead(
            name = "New laptop",
            target = 80_000,
            saved = 85_000,
            verifiedBps = 10_000,
            reached = true,
        )

    /** Draws [state] under a saveable state holder, as the navigation host keeps a screen it has left. */
    private fun show(initial: GoalDetailUiState) {
        state = initial
        compose.setContent {
            val holder = rememberSaveableStateHolder()
            PftTheme(ThemePrefs(dynamicColor = false)) {
                density = LocalDensity.current.density
                if (shown) {
                    holder.SaveableStateProvider("detail") {
                        GoalDetailScreen(state, actions, SnackbarHostState())
                    }
                }
            }
        }
    }

    private fun animatorScale(scale: Float) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, scale)
    }

    private fun count(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().size

    /** How much of the meter's track is filled, 0 to 1; 0 when no fill is drawn. */
    private fun filled(): Float {
        val track =
            compose
                .onNodeWithTag(ProgressMeterTags.TRACK, useUnmergedTree = true)
                .fetchSemanticsNode()
                .size.width
        val fill =
            compose
                .onAllNodesWithTag(ProgressMeterTags.VERIFIED, useUnmergedTree = true)
                .fetchSemanticsNodes()
                .singleOrNull()
                ?.size
                ?.width ?: 0
        return fill.toFloat() / track
    }

    private fun frame() {
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
    }

    /** Runs frames, one at a time, until [count] meters are on screen: the screen has really left or come back. */
    private fun awaitMeters(count: Int) {
        fun meters() =
            compose
                .onAllNodesWithTag(ProgressMeterTags.TRACK, useUnmergedTree = true)
                .fetchSemanticsNodes()
                .size
        var frames = 0
        while (meters() != count) {
            check(frames++ < 10) { "${meters()} meters after $frames frames, not $count" }
            frame()
        }
    }

    private fun settle() {
        compose.mainClock.advanceTimeBy(3_000)
        compose.waitForIdle()
    }

    private fun openMenu() = compose.onNodeWithContentDescription("More options").performClick()

    // ---- the header, the menu and the bar ----

    @Test
    fun `before the goal is read it shows Goal and Back, with no menu and no Edit`() {
        show(GoalDetailUiState())

        compose.onNodeWithText("Goal").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onAllNodesWithContentDescription("More options").fetchSemanticsNodes().size shouldBe 0
        count("Edit") shouldBe 0
        count("Contributions") shouldBe 0
        done shouldBe listOf("back")
    }

    @Test
    fun `an active goal is titled once, says what is saved and of what, and offers Archive and Delete`() {
        show(loaded(detailRead(saved = 55_000)))

        count("Emergency fund") shouldBe 1
        compose.onNodeWithContentDescription("Saved, ₹55,000.00").assertIsDisplayed()
        compose.onNodeWithText("of ₹1,00,000.00").assertIsDisplayed()
        count("Archived") shouldBe 0
        openMenu()
        count("Unarchive") shouldBe 0
        compose.onNodeWithText("Archive").performClick()
        openMenu()
        compose.onNodeWithText("Delete").performClick()
        done shouldBe listOf("Archive", "Delete")
    }

    @Test
    fun `rows that say nothing draw no History heading`() {
        val silent =
            HistoryFixtures.entry(
                "e-1",
                "2026-12-01T06:00:00Z",
                "goal" to "goal-1",
                AuditAction.UPDATE,
                "a_column_the_history_does_not_show" to ("a" to "b"),
            )
        val history = GoalHistoryRead(listOf(silent), HistoryFixtures.names)

        show(loaded(detailRead().copy(history = history)))

        compose.onNodeWithText("Contributions").assertIsDisplayed()
        compose.onAllNodesWithText("History").assertCountEquals(0)
    }

    @Test
    fun `an archived goal says Archived and offers Unarchive`() {
        show(loaded(detailRead(archived = true)))

        compose.onNodeWithText("Archived").assertIsDisplayed()
        openMenu()
        count("Archive") shouldBe 0
        compose.onNodeWithText("Unarchive").performClick()
        done shouldBe listOf("Unarchive")
    }

    @Test
    fun `while an action is in flight the menu and Edit are off`() {
        show(loaded(working = true))

        compose.onNodeWithContentDescription("More options").assertIsNotEnabled()
        compose.onNodeWithText("Edit").assertIsNotEnabled()
    }

    @Test
    fun `Edit opens the form, and Back, More options and Edit are at least 48dp to touch`() {
        show(loaded())

        for (node in listOf(
            compose.onNodeWithContentDescription("Back"),
            compose.onNodeWithContentDescription("More options"),
            compose.onNodeWithText("Edit"),
        )) {
            val height = node.fetchSemanticsNode().touchBoundsInRoot.height
            assertTrue("$height px", height >= 48 * density)
        }
        compose.onNodeWithText("Edit").assertIsEnabled().performClick()
        done shouldBe listOf("edit")
    }

    @Test
    fun `a long name stays on one line between the header buttons and is spoken in full`() {
        val name = "Down payment for the house by the lake near Grandma and the old mill"
        show(loaded(detailRead(name = name)))

        val title = compose.onNodeWithTag(HeaderTags.TITLE_LARGE)
        val layouts = mutableListOf<TextLayoutResult>()
        title.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        layouts.single().lineCount shouldBe 1
        layouts.single().isLineEllipsized(0) shouldBe true
        val node = title.fetchSemanticsNode()
        node.config
            .getOrNull(SemanticsProperties.Text)
            ?.single()
            ?.text shouldBe name
        // Clear of the two header buttons on either side, so nothing is drawn over them.
        val backEnd =
            compose
                .onNodeWithContentDescription("Back")
                .fetchSemanticsNode()
                .boundsInRoot.right
        val menuStart =
            compose
                .onNodeWithContentDescription("More options")
                .fetchSemanticsNode()
                .boundsInRoot.left
        val bounds = node.boundsInRoot
        assertTrue("the title ${bounds.left}..${bounds.right} is under Back", bounds.left >= backEnd)
        assertTrue("the title ${bounds.left}..${bounds.right} is under More options", bounds.right <= menuStart)
    }

    // ---- the meter and the reached motion (GD12, GD13) ----

    @Test
    fun `the meter names the unverified share in words`() {
        show(loaded(detailRead(unverified = 4_000, unverifiedBps = 400)))

        compose
            .onNodeWithTag(ProgressMeterTags.ROOT, useUnmergedTree = true)
            .assertContentDescriptionEquals("Progress meter, part of it unverified")
        // And it is drawn as its own segment, not as part of the solid fill.
        val hatched = compose.onAllNodesWithTag(ProgressMeterTags.UNVERIFIED, useUnmergedTree = true)
        hatched.fetchSemanticsNodes().size shouldBe 1
    }

    @Test
    fun `a reached goal's meter fills from empty when first drawn`() {
        compose.mainClock.autoAdvance = false
        show(loaded(reached))
        frame()

        val atStart = filled()
        assertTrue("the fill started at $atStart", atStart < 0.2f)
        settle()
        filled() shouldBe 1f
    }

    @Test
    fun `with animations removed a reached goal's meter is full at once`() {
        animatorScale(0f)
        compose.mainClock.autoAdvance = false
        show(loaded(reached))
        frame()

        filled() shouldBe 1f
    }

    @Test
    fun `a goal not yet reached draws its share at once`() {
        compose.mainClock.autoAdvance = false
        show(loaded(detailRead(saved = 55_000, verifiedBps = 5_500)))
        frame()

        assertTrue("filled ${filled()}", filled() in 0.54f..0.56f)
    }

    @Test
    fun `the fill is not played again when the screen changes or is returned to`() {
        compose.mainClock.autoAdvance = false
        show(loaded(reached))
        settle()
        filled() shouldBe 1f

        compose.runOnUiThread { state = loaded(reached, working = true) }
        frame()
        filled() shouldBe 1f

        // Left (for a transaction's detail) and returned to.
        compose.runOnUiThread { shown = false }
        awaitMeters(0)
        compose.runOnUiThread { shown = true }
        awaitMeters(1)

        filled() shouldBe 1f
    }
}
