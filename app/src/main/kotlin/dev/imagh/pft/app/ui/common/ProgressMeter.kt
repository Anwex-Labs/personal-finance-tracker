package dev.imagh.pft.app.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.imagh.pft.app.ui.theme.BrandColors
import dev.imagh.pft.app.ui.theme.MoneyColors
import dev.imagh.pft.app.ui.theme.PftTheme

/** Test hooks: stable tags on the parts of a [ProgressMeter] (semantics only; they carry no meaning for users). */
internal object ProgressMeterTags {
    const val ROOT = "progress-meter"
    const val TRACK = "progress-meter-track"
    const val VERIFIED = "progress-meter-verified"
    const val UNVERIFIED = "progress-meter-unverified"
    const val TICK = "progress-meter-tick"
}

/** How thick the bar is. */
private val TRACK_HEIGHT = 8.dp

/** The tick is taller than the bar by this much on each end, so it still shows where the fill covers the track. */
private val TICK_OVERHANG = 3.dp
private val TICK_WIDTH = 3.dp

/** The hatch: diagonal stripes this thick, one every this far along the segment. */
private val HATCH_STROKE = 2.dp
private val HATCH_PERIOD = 6.dp

/** The share of `onSurface` the empty track is drawn with: a quiet channel on any surface, light or dark. */
private const val TRACK_ALPHA = 0.14f

/**
 * The colours of a [ProgressMeter] as plain values, so `ColorContrastTest` can sweep them without a composition.
 *
 * @property track the empty bar. **Translucent** (`onSurface` at a low alpha), so it reads on whatever surface the
 *   meter sits on (the island or the canvas); contrast is measured with it composited over that surface.
 * @property fill the verified fill, by tone.
 * @property tick the threshold tick.
 * @property hatchStripe the stripes of the unverified segment. The gaps between them are the [track] showing through.
 */
internal data class MeterColors(
    val track: Color,
    val fill: Color,
    val tick: Color,
    val hatchStripe: Color,
)

/**
 * The meter colours for [tone]: the money tokens for positive, negative and warning (the same green, red and amber
 * the amounts use) and `onSurfaceVariant` for neutral, on a translucent `onSurface` track with an `onSurface` tick.
 * No literal colours: everything follows the palette and the mode. A pure function so `ColorContrastTest` pins
 * every pair (fill vs track, tick vs track and surface, stripe vs gap) at 3:1 for every palette, mode and surface.
 */
internal fun meterColors(
    tone: MoneyTone,
    money: MoneyColors,
    scheme: ColorScheme,
): MeterColors {
    val fill =
        when (tone) {
            MoneyTone.Neutral -> scheme.onSurfaceVariant
            MoneyTone.Positive -> money.positive
            MoneyTone.Negative -> money.negative
            MoneyTone.Warning -> money.warning
        }
    return MeterColors(
        track = scheme.onSurface.copy(alpha = TRACK_ALPHA),
        fill = fill,
        tick = scheme.onSurface,
        hatchStripe = fill,
    )
}

/**
 * The share of `onCard` the empty track is drawn with on the brand card: over the gradient it keeps the solid `onCard`
 * fill at 3:1 or more against it, on every palette and mode (`ColorContrastTest`).
 */
internal const val CARD_TRACK_ALPHA = 0.22f

/**
 * The meter colours on the brand card (Home's budget pages, plan D4f): the money tokens cannot be drawn on the
 * card (red, amber and green fail against the blue), so every part is `onCard`, the colour all the card's text uses,
 * on a translucent `onCard` track. The status is the page's words ("left", "over by"), never the bar's colour. A pure
 * function so `ColorContrastTest` pins fill, tick and hatch stripe against the track on every gradient stop, every
 * palette and mode.
 */
internal fun cardMeterColors(brand: BrandColors): MeterColors =
    MeterColors(
        track = brand.onCard.copy(alpha = CARD_TRACK_ALPHA),
        fill = brand.onCard,
        tick = brand.onCard,
        hatchStripe = brand.onCard,
    )

/**
 * A thin bar for "how much of a limit is used" (plan D4a, BD10): a track, a solid **verified** fill in the status tone,
 * a **hatched** segment after it for the unverified part (B-3: never told apart by colour alone) and a threshold tick
 * that overhangs the bar. Named consumers: budget rows and detail (D), the Home budget pages, loan rows (F3) and
 * goal rows (G2).
 *
 * The bar is decorative. It has no role and no range, and its parts say nothing; the one node it adds is the root,
 * whose description is [ProgressMeterModel.label]. Placed in a row that merges its descendants, that label is spoken
 * once with the row, and the row's own text must not repeat it. The widths are the model's `drawn…` shares (clamped
 * to the track, see [ProgressMeterModel]); a share of zero draws no segment. Fills the width it is given; it is
 * [TRACK_HEIGHT] thick and as tall as the tick, whatever the font scale.
 *
 * @param model what to draw and say.
 * @param onCard draw it on the brand card (Home's budget pages) in the card's own colours ([cardMeterColors]) instead
 *   of the status tone: the tone is ignored there.
 */
@Composable
fun ProgressMeter(
    model: ProgressMeterModel,
    modifier: Modifier = Modifier,
    onCard: Boolean = false,
) {
    val colors =
        if (onCard) {
            cardMeterColors(PftTheme.brand)
        } else {
            meterColors(model.tone, PftTheme.money, MaterialTheme.colorScheme)
        }
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(TRACK_HEIGHT + TICK_OVERHANG * 2)
            .semantics { contentDescription = model.label }
            .testTag(ProgressMeterTags.ROOT),
    ) {
        Track(model, colors, Modifier.align(Alignment.Center))
        Tick(model, colors, maxWidth)
    }
}

/** The bar: the verified fill, the hatched segment and what is left of the track, side by side. */
@Composable
private fun Track(
    model: ProgressMeterModel,
    colors: MeterColors,
    modifier: Modifier = Modifier,
) {
    val verified = model.drawnVerifiedBps
    val unverified = model.drawnUnverifiedBps
    val rest = FULL_BPS - verified - unverified
    Row(
        modifier
            .fillMaxWidth()
            .height(TRACK_HEIGHT)
            .testTag(ProgressMeterTags.TRACK)
            .clip(RoundedCornerShape(percent = 50))
            .background(colors.track),
    ) {
        // Weights must be positive, so a share of zero is simply not drawn.
        if (verified > 0) {
            Box(
                Modifier
                    .weight(verified.toFloat())
                    .fillMaxHeight()
                    .testTag(ProgressMeterTags.VERIFIED)
                    .background(colors.fill),
            )
        }
        if (unverified > 0) {
            Box(
                Modifier
                    .weight(unverified.toFloat())
                    .fillMaxHeight()
                    .testTag(ProgressMeterTags.UNVERIFIED)
                    .drawBehind { drawHatch(colors.hatchStripe) },
            )
        }
        if (rest > 0) Spacer(Modifier.weight(rest.toFloat()))
    }
}

/**
 * The threshold tick: centred at the model's `drawnThresholdBps` of [trackWidth], and kept whole on the track at
 * either end (a threshold of 0 or 100% puts its edge on the track's edge). A model with no threshold draws none.
 */
@Composable
private fun BoxScope.Tick(
    model: ProgressMeterModel,
    colors: MeterColors,
    trackWidth: Dp,
) {
    val threshold = model.drawnThresholdBps ?: return
    val half = TICK_WIDTH / 2
    val centre = (trackWidth * threshold / FULL_BPS).coerceIn(half, maxOf(half, trackWidth - half))
    Box(
        Modifier
            .align(Alignment.CenterStart)
            .offset(x = centre - half)
            .size(TICK_WIDTH, TRACK_HEIGHT + TICK_OVERHANG * 2)
            .testTag(ProgressMeterTags.TICK)
            .clip(RoundedCornerShape(percent = 50))
            .background(colors.tick),
    )
}

/** Diagonal stripes of [color] across the whole drawing area, clipped to it; the track shows between them. */
private fun DrawScope.drawHatch(color: Color) {
    val period = HATCH_PERIOD.toPx()
    val stroke = HATCH_STROKE.toPx()
    clipRect {
        var x = -size.height
        while (x < size.width) {
            drawLine(color, Offset(x, size.height), Offset(x + size.height, 0f), strokeWidth = stroke)
            x += period
        }
    }
}
