package dev.imagh.pft.app.ui.diagnostics

import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnySibling
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import io.kotest.matchers.shouldBe
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** The diagnostics screen by itself (slice H H2c): what its states draw, and how a row is laid out and read. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h3200dp-xxhdpi")
class DiagnosticsScreenTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val time = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneOffset.UTC)

    private fun show(
        state: DiagnosticsUiState,
        fontScale: Float = 1f,
    ) {
        compose.setContent {
            val density = LocalDensity.current.density
            PftTheme(ThemePrefs(dynamicColor = false)) {
                CompositionLocalProvider(LocalDensity provides Density(density, fontScale)) {
                    Surface { DiagnosticsScreen(state, time, back = {}, onRefresh = {}) }
                }
            }
        }
    }

    private fun shown(snapshot: DiagnosticsSnapshot) = DiagnosticsUiState.Shown(DiagnosticsMapper.groups(snapshot))

    /** A part of one row: the text [text] beside the label [label], or the label itself. */
    private fun part(
        text: String,
        label: String? = null,
    ) = compose.onNode(
        if (label == null) hasText(text) else hasText(text) and hasAnySibling(hasText(label)),
        useUnmergedTree = true,
    )

    private fun layout(
        text: String,
        label: String? = null,
    ): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        part(text, label).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        return results.single()
    }

    /** Every character of [text] is laid out: none is cut off or ellipsized. */
    private fun assertWhole(
        text: String,
        label: String? = null,
    ) {
        val result = layout(text, label)
        result.getLineEnd(result.lineCount - 1, visibleEnd = true) shouldBe text.length
    }

    private fun tappable(): Int =
        compose
            .onAllNodes(SemanticsMatcher("can be tapped") { SemanticsActions.OnClick in it.config })
            .fetchSemanticsNodes()
            .size

    @Test
    fun `only Back and Refresh can be tapped, never a row`() {
        show(shown(HEALTHY_SNAPSHOT))

        compose.onNodeWithContentDescription("Back").assertExists()
        compose.onNodeWithText("Refresh").assertExists()
        compose.onNodeWithText("Screen lock").assertExists()
        tappable() shouldBe 2
    }

    @Test
    fun `while loading there is the header and nothing else`() {
        show(DiagnosticsUiState.Loading)

        compose.onNodeWithContentDescription("Back").assertExists()
        listOf("Refresh", "App", "Couldn't read diagnostics").flatMap {
            compose.onAllNodesWithText(it).fetchSemanticsNodes()
        } shouldBe emptyList()
    }

    @Test
    fun `at normal text size the value sits at the end of its label's line`() {
        show(shown(HEALTHY_SNAPSHOT))

        val label = part("Schema").fetchSemanticsNode().boundsInRoot
        val value = part("11 (app) · 11 (file)", "Schema").fetchSemanticsNode().boundsInRoot
        val row = compose.onNodeWithText("Schema").fetchSemanticsNode().boundsInRoot
        (value.left > label.right) shouldBe true
        (value.top < label.bottom && label.top < value.bottom) shouldBe true
        // The end padding of a list item is 16 to 24dp.
        (row.right - value.right < END_PADDING_DP * compose.density.density) shouldBe true
    }

    @Test
    fun `at a large text size the value goes under its label and nothing is cut`() {
        show(shown(HEALTHY_SNAPSHOT.copy(lastRun = null)), fontScale = 2f)

        val label = part("Time").fetchSemanticsNode().boundsInRoot
        val value = part("Not run since the app started", "Time").fetchSemanticsNode().boundsInRoot
        (value.top >= label.bottom) shouldBe true
        value.left shouldBe label.left
        assertWhole("Not run since the app started", "Time")
        assertWhole("File size (without log)")
        assertWhole("2 · newest schema 10", "Safety copies")
    }

    @Test
    fun `just under the large size a long value wraps beside a label that stays whole`() {
        show(shown(HEALTHY_SNAPSHOT.copy(lastRun = null)), fontScale = 1.4f)

        val value = "Not run since the app started"
        layout("Time").lineCount shouldBe 1
        assertWhole("Time")
        assertWhole(value, "Time")
        val labelEnd = part("Time").fetchSemanticsNode().boundsInRoot.right
        (part(value, "Time").fetchSemanticsNode().boundsInRoot.left > labelEnd) shouldBe true
    }

    @Test
    fun `the warning symbol comes before the value it marks`() {
        show(shown(HEALTHY_SNAPSHOT.copy(encrypted = false)))

        val symbol =
            compose
                .onNode(hasContentDescription("Warning"), useUnmergedTree = true)
                .fetchSemanticsNode()
                .boundsInRoot
        val value = part("Not encrypted", "Encryption").fetchSemanticsNode().boundsInRoot
        (symbol.right <= value.left) shouldBe true
        (symbol.width > 0f) shouldBe true
    }

    private companion object {
        const val END_PADDING_DP = 25
    }
}
