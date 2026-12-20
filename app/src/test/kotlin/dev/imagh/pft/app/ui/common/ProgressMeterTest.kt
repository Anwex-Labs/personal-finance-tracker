package dev.imagh.pft.app.ui.common

import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.core.view.drawToBitmap
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.MoneyColors
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemeMode
import dev.imagh.pft.app.ui.theme.ThemePrefs
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * `ProgressMeter` (plan D4a, BD10): the widths its basis points give, the hatched unverified segment (B-3: never colour
 * alone), the threshold tick, a full fill over 100%, and a bar that is silent except for its one label. Geometry is
 * read by test tag from the unmerged tree; colours and the hatch are read from the real draw pass.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xxhdpi")
class ProgressMeterTest {
    @get:Rule
    val compose = HostedComposeRule()

    private companion object {
        const val LABEL = "30% used, 15% unverified, alert at 80%"
        const val TRACK_DP = 300
        const val TRACK_HEIGHT_DP = 8
        const val TOLERANCE_PX = 1.5f
        const val COLOUR_TOLERANCE = 0.03f
        const val MIN_HATCH_TRANSITIONS = 6
    }

    private var model by mutableStateOf(meter(3_000, 1_500, 8_000))
    private var view: View? = null
    private var density = 1f
    private var colors: MeterColors? = null
    private var island = Color.Unspecified
    private var money: MoneyColors? = null
    private var scheme: ColorScheme? = null

    private fun meter(
        verified: Int,
        unverified: Int = 0,
        threshold: Int? = 8_000,
        tone: MoneyTone = MoneyTone.Positive,
    ) = ProgressMeterModel(verified, unverified, threshold, tone, LABEL)

    private fun show(
        initial: ProgressMeterModel,
        dark: Boolean = false,
    ) {
        model = initial
        compose.setContent {
            view = LocalView.current
            density = LocalDensity.current.density
            val mode = if (dark) ThemeMode.DARK else ThemeMode.LIGHT
            PftTheme(ThemePrefs(mode = mode, dynamicColor = false)) {
                island = PftTheme.surfaces.island
                money = PftTheme.money
                scheme = MaterialTheme.colorScheme
                colors = meterColors(model.tone, PftTheme.money, MaterialTheme.colorScheme)
                Surface(color = island) {
                    // The padding keeps the surface's clip off the meter, so a tick that strays shows in its bounds.
                    Box(Modifier.padding(16.dp).width(TRACK_DP.dp)) { ProgressMeter(model) }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun change(next: ProgressMeterModel) {
        compose.runOnUiThread { model = next }
        compose.waitForIdle()
    }

    private fun part(tag: String): SemanticsNodeInteraction = compose.onNodeWithTag(tag, useUnmergedTree = true)

    private fun count(tag: String) = compose.onAllNodesWithTag(tag, useUnmergedTree = true)

    private fun bounds(tag: String): Rect = part(tag).fetchSemanticsNode().boundsInRoot

    private fun assertNear(
        message: String,
        expected: Float,
        actual: Float,
    ) = assertTrue("$message: expected $expected px, was $actual px", abs(expected - actual) <= TOLERANCE_PX)

    private fun trackWidth() = bounds(ProgressMeterTags.TRACK).width

    // --- geometry ------------------------------------------------------------------------------

    @Test
    fun `the track is the full width, 8dp thick`() {
        show(meter(3_000))
        assertNear("track width", TRACK_DP * density, trackWidth())
        assertNear("track height", TRACK_HEIGHT_DP * density, bounds(ProgressMeterTags.TRACK).height)
    }

    @Test
    fun `the verified fill has the width its basis points give, from the track's start`() {
        show(meter(3_000))
        val track = bounds(ProgressMeterTags.TRACK)
        val verified = bounds(ProgressMeterTags.VERIFIED)
        assertNear("verified width", track.width * 0.30f, verified.width)
        assertNear("verified start", track.left, verified.left)
        assertNear("verified height", track.height, verified.height)
    }

    @Test
    fun `the unverified segment follows the verified fill and has the width its basis points give`() {
        show(meter(3_000, 1_500))
        val track = bounds(ProgressMeterTags.TRACK)
        val verified = bounds(ProgressMeterTags.VERIFIED)
        val unverified = bounds(ProgressMeterTags.UNVERIFIED)
        assertNear("unverified width", track.width * 0.15f, unverified.width)
        assertNear("unverified start", verified.right, unverified.left)
    }

    @Test
    fun `widths follow the model when it changes`() {
        show(meter(3_000, 1_500))
        change(meter(5_000, 2_500))
        val track = trackWidth()
        assertNear("verified width", track * 0.50f, bounds(ProgressMeterTags.VERIFIED).width)
        assertNear("unverified width", track * 0.25f, bounds(ProgressMeterTags.UNVERIFIED).width)
    }

    @Test
    fun `a share of zero draws no segment at all`() {
        show(meter(0, 0))
        count(ProgressMeterTags.VERIFIED).assertCountEquals(0)
        count(ProgressMeterTags.UNVERIFIED).assertCountEquals(0)
        count(ProgressMeterTags.TRACK).assertCountEquals(1)
    }

    @Test
    fun `a negative share draws nothing, never a segment of negative or reversed width`() {
        show(meter(-500, -100))
        count(ProgressMeterTags.VERIFIED).assertCountEquals(0)
        count(ProgressMeterTags.UNVERIFIED).assertCountEquals(0)
    }

    @Test
    fun `an unverified segment alone starts at the track's start`() {
        show(meter(0, 2_500))
        count(ProgressMeterTags.VERIFIED).assertCountEquals(0)
        assertNear(
            "unverified start",
            bounds(ProgressMeterTags.TRACK).left,
            bounds(ProgressMeterTags.UNVERIFIED).left,
        )
    }

    @Test
    fun `over 100 percent the verified fill is the whole track and no unverified segment is drawn`() {
        show(meter(12_500, 500, tone = MoneyTone.Negative))
        val track = bounds(ProgressMeterTags.TRACK)
        val verified = bounds(ProgressMeterTags.VERIFIED)
        assertNear("verified width", track.width, verified.width)
        assertNear("verified start", track.left, verified.left)
        count(ProgressMeterTags.UNVERIFIED).assertCountEquals(0)
    }

    @Test
    fun `verified and unverified together never draw past the track's end`() {
        show(meter(9_000, 3_000))
        val track = bounds(ProgressMeterTags.TRACK)
        val unverified = bounds(ProgressMeterTags.UNVERIFIED)
        assertNear("unverified width is what is left", track.width * 0.10f, unverified.width)
        assertTrue("unverified ends at ${unverified.right} past ${track.right}", unverified.right <= track.right + 1f)
    }

    // --- threshold tick ------------------------------------------------------------------------

    private fun tickCentre() = bounds(ProgressMeterTags.TICK).center.x

    @Test
    fun `the threshold tick sits at its basis points of the track`() {
        show(meter(3_000, 0, threshold = 8_000))
        val track = bounds(ProgressMeterTags.TRACK)
        assertNear("tick centre at 80%", track.left + track.width * 0.80f, tickCentre())
        change(meter(3_000, 0, threshold = 5_000))
        assertNear("tick centre at 50%", track.left + track.width * 0.50f, tickCentre())
    }

    @Test
    fun `a meter with no threshold draws no tick, and a threshold of zero still does`() {
        show(meter(3_000, 0, threshold = null))
        count(ProgressMeterTags.TICK).assertCountEquals(0)
        change(meter(3_000, 0, threshold = 0))
        count(ProgressMeterTags.TICK).assertCountEquals(1)
    }

    @Test
    fun `the tick stays whole on the track at both ends and for out of range thresholds`() {
        show(meter(3_000, 0, threshold = 0))
        val track = bounds(ProgressMeterTags.TRACK)
        for (threshold in listOf(-5, 0, 10_000, 25_000)) {
            change(meter(3_000, 0, threshold = threshold))
            val tick = bounds(ProgressMeterTags.TICK)
            assertTrue("tick at $threshold starts at ${tick.left} before ${track.left}", tick.left >= track.left - 1f)
            assertTrue("tick at $threshold ends at ${tick.right} past ${track.right}", tick.right <= track.right + 1f)
        }
        change(meter(3_000, 0, threshold = 25_000))
        assertNear("a threshold past the end sits at the end", track.right, bounds(ProgressMeterTags.TICK).right)
        change(meter(3_000, 0, threshold = -5))
        assertNear("a negative threshold sits at the start", track.left, bounds(ProgressMeterTags.TICK).left)
    }

    @Test
    fun `the tick is taller than the track and centred on it, so it shows over the fill`() {
        show(meter(9_000, 0, threshold = 8_000))
        val track = bounds(ProgressMeterTags.TRACK)
        val tick = bounds(ProgressMeterTags.TICK)
        assertTrue("tick ${tick.height} is not taller than track ${track.height}", tick.height > track.height)
        assertNear("tick centre y", track.center.y, tick.center.y)
    }

    // --- semantics -----------------------------------------------------------------------------

    @Test
    fun `the meter says its label once and nothing else`() {
        show(meter(3_000, 1_500))
        compose.onAllNodesWithContentDescription(LABEL, useUnmergedTree = true).assertCountEquals(1)
        compose.onAllNodesWithContentDescription(LABEL).assertCountEquals(1)
        part(ProgressMeterTags.ROOT).assert(
            SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf(LABEL)),
        )
    }

    @Test
    fun `the bar's parts have no semantics, no description, no role, no range and no text`() {
        show(meter(3_000, 1_500))
        val tags =
            listOf(
                ProgressMeterTags.TRACK,
                ProgressMeterTags.VERIFIED,
                ProgressMeterTags.UNVERIFIED,
                ProgressMeterTags.TICK,
            )
        val silent =
            listOf(
                SemanticsProperties.ContentDescription,
                SemanticsProperties.Role,
                SemanticsProperties.ProgressBarRangeInfo,
                SemanticsProperties.Text,
                SemanticsProperties.StateDescription,
            )
        for (tag in tags) {
            for (property in silent) {
                part(tag).assert(SemanticsMatcher.keyNotDefined(property))
            }
        }
    }

    // --- colour and hatch, from the real draw pass ---------------------------------------------

    private fun bitmapPixel(
        x: Float,
        y: Float,
    ): Color {
        var argb = 0
        compose.runOnUiThread { argb = view!!.drawToBitmap().getPixel(x.toInt(), y.toInt()) }
        return Color(argb)
    }

    private fun distance(
        a: Color,
        b: Color,
    ) = abs(a.red - b.red) + abs(a.green - b.green) + abs(a.blue - b.blue)

    private fun assertColour(
        message: String,
        expected: Color,
        actual: Color,
    ) = assertTrue("$message: expected $expected, was $actual", distance(expected, actual) <= COLOUR_TOLERANCE)

    /** The pixels along [tag]'s middle line, inset by 2px at each end (the segment's own colours only). */
    private fun middleLine(tag: String): List<Color> {
        val r = bounds(tag)
        var row = emptyList<Color>()
        compose.runOnUiThread {
            val bitmap = view!!.drawToBitmap()
            row = (r.left.toInt() + 2 until r.right.toInt() - 2).map { Color(bitmap.getPixel(it, r.center.y.toInt())) }
        }
        return row
    }

    @Test
    fun `each tone is drawn in its own colour and they all differ`() {
        val seen = mutableListOf<Color>()
        show(meter(3_000, 0, tone = MoneyTone.Neutral))
        for (tone in MoneyTone.entries) {
            change(meter(3_000, 0, tone = tone))
            val v = bounds(ProgressMeterTags.VERIFIED)
            val pixel = bitmapPixel(v.center.x, v.center.y)
            val expected = meterColors(tone, checkNotNull(money), checkNotNull(scheme)).fill
            assertColour("$tone fill", expected, pixel)
            seen += pixel
        }
        for (a in seen.indices) {
            for (b in a + 1 until seen.size) {
                assertTrue("tones $a and $b draw the same colour", distance(seen[a], seen[b]) > COLOUR_TOLERANCE)
            }
        }
    }

    @Test
    fun `in dark mode the fill is the dark theme's colour, not the light one`() {
        show(meter(3_000, 0, tone = MoneyTone.Warning), dark = true)
        val v = bounds(ProgressMeterTags.VERIFIED)
        assertColour("dark warning fill", checkNotNull(colors).fill, bitmapPixel(v.center.x, v.center.y))
        assertColour("dark warning is the dark token", Color(0xFFF2C14E), checkNotNull(colors).fill)
    }

    @Test
    fun `the verified fill is solid, with no hatch`() {
        show(meter(5_000, 0))
        val fill = checkNotNull(colors).fill
        val pixels = middleLine(ProgressMeterTags.VERIFIED)
        assertTrue("verified fill has ${pixels.size} pixels", pixels.size > 100)
        pixels.forEachIndexed { i, p -> assertColour("verified pixel $i", fill, p) }
    }

    @Test
    fun `the unverified segment is hatched, alternating between the stripe and the gap`() {
        show(meter(3_000, 4_000))
        val stripe = checkNotNull(colors).hatchStripe
        val gap = checkNotNull(colors).track.compositeOver(island)
        val pixels = middleLine(ProgressMeterTags.UNVERIFIED)
        val isStripe = pixels.map { distance(it, stripe) < distance(it, gap) }
        val transitions = isStripe.zipWithNext().count { (a, b) -> a != b }
        assertTrue("the segment has ${isStripe.count { it }} stripe pixels", isStripe.any { it })
        assertTrue("the segment has ${isStripe.count { !it }} gap pixels", isStripe.any { !it })
        assertTrue("the hatch alternates only $transitions times", transitions >= MIN_HATCH_TRANSITIONS)
    }

    @Test
    fun `the hatch is the same in dark mode, in the dark theme's colours`() {
        show(meter(3_000, 4_000, tone = MoneyTone.Negative), dark = true)
        val stripe = checkNotNull(colors).hatchStripe
        val gap = checkNotNull(colors).track.compositeOver(island)
        val pixels = middleLine(ProgressMeterTags.UNVERIFIED)
        val isStripe = pixels.map { distance(it, stripe) < distance(it, gap) }
        assertTrue("dark hatch alternates", isStripe.zipWithNext().count { (a, b) -> a != b } >= MIN_HATCH_TRANSITIONS)
        assertTrue("no pixel is the dark stripe colour", pixels.any { distance(it, stripe) <= COLOUR_TOLERANCE })
        assertTrue("no pixel is the dark gap colour", pixels.any { distance(it, gap) <= COLOUR_TOLERANCE })
    }

    @Test
    fun `the tick is drawn in the tick colour over the track`() {
        show(meter(3_000, 0, threshold = 8_000))
        val t = bounds(ProgressMeterTags.TICK)
        assertColour("tick", checkNotNull(colors).tick, bitmapPixel(t.center.x, t.center.y))
    }

    @Test
    fun `the unfilled track is the track colour over the surface, so a short fill reads as part of a bar`() {
        show(meter(1_000, 0, threshold = 8_000))
        val track = bounds(ProgressMeterTags.TRACK)
        val expected = checkNotNull(colors).track.compositeOver(island)
        assertColour("empty track", expected, bitmapPixel(track.left + track.width * 0.5f, track.center.y))
    }
}
