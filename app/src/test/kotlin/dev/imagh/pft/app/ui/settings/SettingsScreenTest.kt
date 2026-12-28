package dev.imagh.pft.app.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import dev.imagh.pft.app.security.AutoLockTimeout
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import io.kotest.matchers.shouldBe
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The Settings screen (slice H1c, plan HD7) drawn from fake state: its two sections, the "Lock after" row and its
 * sheet of five choices, the About rows, and what a screen reader is given for each.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xxhdpi")
class SettingsScreenTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val chosen = mutableListOf<AutoLockTimeout>()
    private val taps = mutableListOf<String>()
    private var state by mutableStateOf(SettingsUiState(lockAfter = AutoLockTimeout.M1))
    private var density = 1f

    private fun screen(
        withDiagnostics: Boolean = false,
        fontScale: Float = 1f,
    ): @Composable () -> Unit =
        {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                PftTheme(ThemePrefs(dynamicColor = false)) {
                    density = LocalDensity.current.density
                    SettingsScreen(
                        state,
                        versionName = "0.1.0",
                        versionCode = 1,
                        back = { taps += "back" },
                        onLockAfterChosen = { chosen += it },
                        onOpenDiagnostics = if (withDiagnostics) ({ taps += "diagnostics" }) else null,
                    )
                }
            }
        }

    private fun show(
        withDiagnostics: Boolean = false,
        fontScale: Float = 1f,
    ) = compose.setContent(screen(withDiagnostics, fontScale))

    private fun count(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().size

    private val isChoice = SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)

    private val isGroup = SemanticsMatcher.keyIsDefined(SemanticsProperties.SelectableGroup)

    private fun choice(label: String) = compose.onNode(hasText(label) and isChoice)

    private fun openSheet() = compose.onNodeWithText("Lock after").performClick()

    private fun sheetOpen() = compose.onAllNodes(isChoice).fetchSemanticsNodes().isNotEmpty()

    private fun SemanticsNode.tappable() = config.contains(SemanticsActions.OnClick)

    private fun SemanticsNode.texts() =
        config
            .getOrNull(SemanticsProperties.Text)
            .orEmpty()
            .map { it.text }
            .sorted()

    private fun assertRowTallEnough(text: String) {
        val height =
            compose
                .onNodeWithText(text)
                .fetchSemanticsNode()
                .size.height
        assertTrue("the $text row is $height px tall", height >= 48 * density)
    }

    private val labels = listOf("Immediately", "30 seconds", "1 minute", "5 minutes", "15 minutes")

    @Test
    fun `it is titled Settings, with Security and About as headings, and Back goes back`() {
        show()

        assertTrue(count("Settings") > 0)
        listOf("Security", "About").forEach {
            val heading = compose.onNodeWithText(it).fetchSemanticsNode()
            heading.config.contains(SemanticsProperties.Heading) shouldBe true
        }
        compose.onNodeWithContentDescription("Back").performClick()

        taps shouldBe listOf("back")
    }

    @Test
    fun `Lock after is one tappable button that says its name and the saved choice`() {
        state = SettingsUiState(lockAfter = AutoLockTimeout.M15)
        show()

        val row = compose.onNodeWithText("Lock after").fetchSemanticsNode()

        row.texts() shouldBe listOf("15 minutes", "Lock after")
        row.tappable() shouldBe true
        row.config.getOrNull(SemanticsProperties.Role) shouldBe Role.Button
        assertRowTallEnough("Lock after")
        sheetOpen() shouldBe false
    }

    @Test
    fun `before the value is read the row shows no value and cannot be tapped`() {
        state = SettingsUiState()
        show()

        val row = compose.onNodeWithText("Lock after").fetchSemanticsNode()

        row.texts() shouldBe listOf("Lock after")
        row.tappable() shouldBe false
        labels.forEach { count(it) shouldBe 0 }
    }

    @Test
    fun `the sheet offers the five choices, shortest first, as one radio group with the saved one selected`() {
        show()
        openSheet()

        compose.onNodeWithText("Counted from when you leave the app.").assertIsDisplayed()
        compose.onAllNodes(isGroup).fetchSemanticsNodes().size shouldBe 1
        compose.onAllNodes(isChoice and hasAnyAncestor(isGroup)).fetchSemanticsNodes().size shouldBe 5
        val tops =
            labels.map { label ->
                val node = choice(label).fetchSemanticsNode()
                node.texts() shouldBe listOf(label)
                node.config.getOrNull(SemanticsProperties.Role) shouldBe Role.RadioButton
                assertTrue("$label is ${node.size.height} px tall", node.size.height >= 48 * density)
                node.positionInRoot.y
            }
        tops shouldBe tops.sorted()
        choice("1 minute").assertIsSelected()
        (labels - "1 minute").forEach { choice(it).assertIsNotSelected() }
    }

    @Test
    fun `a different saved choice is the one selected`() {
        state = SettingsUiState(lockAfter = AutoLockTimeout.IMMEDIATELY)
        show()
        openSheet()

        choice("Immediately").assertIsSelected()
        (labels - "Immediately").forEach { choice(it).assertIsNotSelected() }
    }

    @Test
    fun `choosing reports that choice and closes the sheet`() {
        show()
        openSheet()

        choice("5 minutes").performClick()
        compose.waitForIdle()

        chosen shouldBe listOf(AutoLockTimeout.M5)
        sheetOpen() shouldBe false
    }

    @Test
    fun `a second tap while the sheet closes is not reported`() {
        show()
        openSheet()
        val five = choice("5 minutes").fetchSemanticsNode()
        val fifteen = choice("15 minutes").fetchSemanticsNode()

        compose.runOnUiThread {
            five.config[SemanticsActions.OnClick].action?.invoke()
            fifteen.config[SemanticsActions.OnClick].action?.invoke()
        }
        compose.waitForIdle()

        chosen shouldBe listOf(AutoLockTimeout.M5)
    }

    @Test
    fun `the sheet can be opened again after a choice`() {
        show()
        openSheet()
        choice("5 minutes").performClick()
        compose.waitForIdle()

        openSheet()
        choice("15 minutes").performClick()
        compose.waitForIdle()

        chosen shouldBe listOf(AutoLockTimeout.M5, AutoLockTimeout.M15)
    }

    @Test
    fun `an open sheet comes back when the saved state of the screen is restored`() {
        val tester = StateRestorationTester(compose)
        tester.setContent(screen())
        openSheet()

        tester.emulateSavedInstanceStateRestore()
        compose.waitForIdle()

        choice("1 minute").assertIsSelected()
        chosen shouldBe emptyList()
    }

    @Test
    @Config(qualifiers = "w640dp-h360dp-xxhdpi")
    fun `every choice can be reached in a short window at large text`() {
        show(fontScale = 2f)
        openSheet()

        choice("15 minutes").performScrollTo().assertIsDisplayed().performClick()
        compose.waitForIdle()

        chosen shouldBe listOf(AutoLockTimeout.M15)
    }

    @Test
    fun `a failed save shows the fixed message, announced politely`() {
        show()
        count("Couldn't save. Try again.") shouldBe 0

        compose.runOnUiThread { state = state.copy(saveFailed = true) }
        compose.waitForIdle()

        val message = compose.onNodeWithText("Couldn't save. Try again.").assertIsDisplayed().fetchSemanticsNode()
        message.config.getOrNull(SemanticsProperties.LiveRegion) shouldBe LiveRegionMode.Polite
    }

    @Test
    fun `Diagnostics is a row that opens diagnostics`() {
        show(withDiagnostics = true)

        assertRowTallEnough("Diagnostics")
        compose.onNodeWithText("Diagnostics").fetchSemanticsNode().tappable() shouldBe true
        compose.onNodeWithText("Diagnostics").performClick()

        taps shouldBe listOf("diagnostics")
    }

    @Test
    fun `without a place to go there is no Diagnostics row, so no control does nothing`() {
        show()

        count("Version") shouldBe 1
        count("Diagnostics") shouldBe 0
    }

    @Test
    fun `the version row says the version name and code, and is not a button`() {
        show()

        val row = compose.onNodeWithText("Version").fetchSemanticsNode()

        row.texts() shouldBe listOf("0.1.0 (1)", "Version")
        row.tappable() shouldBe false
        assertRowTallEnough("Version")
    }
}
