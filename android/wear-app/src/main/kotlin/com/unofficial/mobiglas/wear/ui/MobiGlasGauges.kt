package com.unofficial.mobiglas.wear.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.CurvedLayout
import androidx.wear.compose.foundation.CurvedModifier
import androidx.wear.compose.foundation.padding
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.curvedText
import com.unofficial.mobiglas.wear.R
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

enum class HudPodSlot {
    TOP_LEFT,
    TOP_RIGHT,
    MID_LEFT,
    MID_RIGHT,
    BOT_LEFT,
    BOT_RIGHT,
}

@Immutable
data class PodSlotData(
    val slot: HudPodSlot,
    val label: String,
    val valueText: String,
    @param:DrawableRes val iconRes: Int? = null,
    val valueColor: Color? = null,
    val borderAccent: Color? = null,
    val compactValue: Boolean = false,
)

internal data class PodRowSpec(
    val yTop: Double,
    val yBot: Double,
    val centroidDx: Float,
    val centroidDy: Float,
    val boxWidthDp: Float,
    val boxHeightDp: Float,
    val isBottomSmall: Boolean,
)

internal fun rowSpecFor(slot: HudPodSlot): PodRowSpec = when (slot) {
    HudPodSlot.TOP_LEFT, HudPodSlot.TOP_RIGHT -> PodRowSpec(
        yTop = 78.0,
        yBot = 164.0,
        centroidDx = 77.0f,
        centroidDy = -101.0f,
        boxWidthDp = 62f,
        boxHeightDp = 38f,
        isBottomSmall = false,
    )
    HudPodSlot.MID_LEFT, HudPodSlot.MID_RIGHT -> PodRowSpec(
        yTop = 175.0,
        yBot = 263.0,
        centroidDx = 102.1f,
        centroidDy = -6.0f,
        boxWidthDp = 74f,
        boxHeightDp = 40f,
        isBottomSmall = false,
    )
    HudPodSlot.BOT_LEFT, HudPodSlot.BOT_RIGHT -> PodRowSpec(
        yTop = 274.0,
        yBot = 346.0,
        centroidDx = 89.9f,
        centroidDy = 85.0f,
        boxWidthDp = 66f,
        boxHeightDp = 32f,
        isBottomSmall = true,
    )
}

/**
 * Full-screen SuitLink OLED backdrop for the watch app (no bezel side gauges):
 * radial depth glow (`#051018` -> `#030A10` -> `#000000`), radially fading
 * 16px-pitch dot-matrix grid, 9h/3h reticle ticks, and 4 rotated framing brackets.
 */
@Composable
fun SuitLinkBackdrop(
    isAmbient: Boolean,
    showReticle: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val palette = LocalSuitLinkPalette.current

    Canvas(modifier = modifier.fillMaxSize()) {
        drawRect(color = Color.Black)

        val w = size.width
        val h = size.height
        val cx = w / 2f
        val cy = h / 2f
        val half = minOf(w, h) / 2f
        val rMax = half * 0.88f

        if (!isAmbient) {
            drawCircle(
                brush = Brush.radialGradient(
                    0.00f to palette.radialCenter,
                    0.70f to palette.radialMid,
                    1.00f to Color.Transparent,
                    center = Offset(cx, cy),
                    radius = rMax,
                ),
                radius = rMax,
                center = Offset(cx, cy),
            )

            // 16px watch-face pitch (~8.dp at 320 dpi), centered on (cx, cy)
            val pitch = 8.dp.toPx()
            val dotRadius = 0.72.dp.toPx()
            val maxSteps = ceil(rMax / pitch).toInt()
            for (iy in -maxSteps..maxSteps) {
                val dy = iy * pitch
                val y = cy + dy
                for (ix in -maxSteps..maxSteps) {
                    val dx = ix * pitch
                    val dist = hypot(dx, dy)
                    if (dist >= rMax) continue
                    val fade = dotFadeAlpha(dist / rMax)
                    if (fade <= 0.01f) continue
                    drawCircle(
                        color = palette.dotColor.copy(alpha = fade),
                        radius = dotRadius,
                        center = Offset(cx + dx, y),
                    )
                }
            }
        }

        if (showReticle) {
            // Reticle ticks (9h & 3h) + 4 framing brackets matching watchface.xml
            val tickColor = if (isAmbient) palette.reticleTick.copy(alpha = 0.24f) else palette.reticleTick
            val tickOuter = half * (211.5f / 225f)
            val tickInner = half * (195.4f / 225f)
            val tickStroke = 1.35.dp.toPx()
            drawLine(
                color = tickColor,
                start = Offset(cx - tickOuter, cy),
                end = Offset(cx - tickInner, cy),
                strokeWidth = tickStroke,
                cap = StrokeCap.Round,
            )
            drawLine(
                color = tickColor,
                start = Offset(cx + tickInner, cy),
                end = Offset(cx + tickOuter, cy),
                strokeWidth = tickStroke,
                cap = StrokeCap.Round,
            )

            val bracketAngles = floatArrayOf(330.25f, 29.75f, 150.25f, 210.0f)
            val bWidth = 1.15.dp.toPx()
            val bHeight = 5.4.dp.toPx()
            val bTop = cy - half * (209.5f / 225f)
            bracketAngles.forEach { angle ->
                rotate(degrees = angle, pivot = Offset(cx, cy)) {
                    drawRoundRect(
                        color = tickColor,
                        topLeft = Offset(cx - bWidth / 2f, bTop),
                        size = Size(bWidth, bHeight),
                        cornerRadius = CornerRadius(bWidth / 2f, bWidth / 2f),
                    )
                }
            }
        }
    }
}

private fun dotFadeAlpha(t: Float): Float = when {
    t <= 0.55f -> lerp(0.16f, 0.24f, t / 0.55f)
    t <= 0.63f -> lerp(0.24f, 1.00f, (t - 0.55f) / 0.08f)
    t <= 0.79f -> lerp(1.00f, 0.72f, (t - 0.63f) / 0.16f)
    t <= 0.87f -> lerp(0.72f, 0.33f, (t - 0.79f) / 0.08f)
    t <= 0.95f -> lerp(0.33f, 0.14f, (t - 0.87f) / 0.08f)
    t < 1.00f -> lerp(0.14f, 0.00f, (t - 0.95f) / 0.05f)
    else -> 0f
}

private fun lerp(a: Float, b: Float, f: Float): Float = a + (b - a) * f

/**
 * Computes exact C1-smooth watch-face annular-sector vertices in normalized `450 × 450` space
 * for the 2×3 curved pod grid (`rOut = 186.0` clearing `9h`/`3h` reticle ticks at `195.4`,
 * continuous gentle concave inner spine `rIn = 900.0`, fillets `fOut = 5.0`, `fIn = 7.0`).
 */
internal fun buildSixPodVertices(slot: HudPodSlot): List<Pair<Double, Double>> {
    val row = rowSpecFor(slot)
    val cx = 225.0
    val cy = 225.0
    val rOut = 186.0
    val rIn = 900.0
    val cxIn = 219.0 + sqrt(rIn * rIn - 149.0 * 149.0)
    val fOut = 5.0
    val fIn = 7.0
    val yTop = row.yTop
    val yBot = row.yBot

    // Four exact fillet circle centers in left-column 450x450 space
    val ycOT = yTop + fOut
    val xcOT = cx - sqrt((rOut - fOut) * (rOut - fOut) - (cy - ycOT) * (cy - ycOT))
    val ycOB = yBot - fOut
    val xcOB = cx - sqrt((rOut - fOut) * (rOut - fOut) - (cy - ycOB) * (cy - ycOB))
    val ycIB = yBot - fIn
    val xcIB = cxIn - sqrt((rIn + fIn) * (rIn + fIn) - (cy - ycIB) * (cy - ycIB))
    val ycIT = yTop + fIn
    val xcIT = cxIn - sqrt((rIn + fIn) * (rIn + fIn) - (cy - ycIT) * (cy - ycIT))

    val pts = ArrayList<Pair<Double, Double>>(76)

    fun appendArc(ccx: Double, ccy: Double, r: Double, aStart: Double, aEnd: Double, steps: Int) {
        for (i in 0..steps) {
            val a = aStart + (aEnd - aStart) * (i.toDouble() / steps)
            pts.add((ccx + r * cos(a)) to (ccy + r * sin(a)))
        }
    }

    fun shortestDelta(from: Double, to: Double, ccwInScreen: Boolean): Double {
        var d = to - from
        while (d > PI) d -= 2.0 * PI
        while (d < -PI) d += 2.0 * PI
        if (ccwInScreen && d > 0) d -= 2.0 * PI // y-down: negative delta sweeps CCW visually
        if (!ccwInScreen && d < 0) d += 2.0 * PI
        return d
    }

    // 1. Outer-top fillet (top -90° -> outer radial direction, CCW visually)
    val aOtStart = -PI / 2.0
    val aOtEnd = atan2(ycOT - cy, xcOT - cx)
    appendArc(xcOT, ycOT, fOut, aOtStart, aOtStart + shortestDelta(aOtStart, aOtEnd, ccwInScreen = true), 8)

    // 2. Outer concentric arc (OT -> OB, CCW visually — handles ±π branch cut for Row 1)
    val aOuterStart = aOtEnd
    val aOuterEnd = atan2(ycOB - cy, xcOB - cx)
    appendArc(cx, cy, rOut, aOuterStart, aOuterStart + shortestDelta(aOuterStart, aOuterEnd, ccwInScreen = true), 22)

    // 3. Outer-bottom fillet (outer radial -> bottom edge +90°, CCW visually)
    val aObStart = aOuterEnd
    val aObEnd = PI / 2.0
    appendArc(xcOB, ycOB, fOut, aObStart, aObStart + shortestDelta(aObStart, aObEnd, ccwInScreen = true), 8)

    // 4. Inner-bottom fillet (bottom edge +90° -> toward inner arc center, CCW visually)
    val aIbStart = PI / 2.0
    val aIbEnd = atan2(cy - ycIB, cxIn - xcIB)
    appendArc(xcIB, ycIB, fIn, aIbStart, aIbStart + shortestDelta(aIbStart, aIbEnd, ccwInScreen = true), 8)

    // 5. Inner concave arc (IB -> IT around (cxIn, cy), CW visually in y-down)
    val aInnerStart = atan2(ycIB - cy, xcIB - cxIn)
    val aInnerEnd = atan2(ycIT - cy, xcIT - cxIn)
    appendArc(cxIn, cy, rIn, aInnerStart, aInnerStart + shortestDelta(aInnerStart, aInnerEnd, ccwInScreen = false), 16)

    // 6. Inner-top fillet (toward inner arc center -> top edge -90°, CCW visually)
    val aItStart = atan2(cy - ycIT, cxIn - xcIT)
    val aItEnd = -PI / 2.0
    appendArc(xcIT, ycIT, fIn, aItStart, aItStart + shortestDelta(aItStart, aItEnd, ccwInScreen = true), 8)

    val signX = when (slot) {
        HudPodSlot.TOP_RIGHT, HudPodSlot.MID_RIGHT, HudPodSlot.BOT_RIGHT -> -1.0
        else -> 1.0
    }
    return pts.map { (px, py) -> (cx + (px - cx) * signX) to py }
}

fun buildSixPodPath(slot: HudPodSlot, canvasSize: Size): Path {
    val scale = minOf(canvasSize.width, canvasSize.height) / 450.0
    val midX = canvasSize.width / 2.0
    val midY = canvasSize.height / 2.0
    val verts = buildSixPodVertices(slot)
    val path = Path()
    verts.forEachIndexed { idx, (px, py) ->
        val sx = (midX + (px - 225.0) * scale).toFloat()
        val sy = (midY + (py - 225.0) * scale).toFloat()
        if (idx == 0) path.moveTo(sx, sy) else path.lineTo(sx, sy)
    }
    path.close()
    return path
}

/**
 * Spatial 2×3 grid rendering 6 exact curved watch-face annular-sector HUD pods
 * (bottom pair visibly more compact along the lower bezel curve).
 */
@Composable
fun SuitLinkSixPodGrid(
    pods: List<PodSlotData>,
    isAmbient: Boolean,
    modifier: Modifier = Modifier,
) {
    val palette = LocalSuitLinkPalette.current

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val dim = minOf(maxWidth, maxHeight)

        Canvas(modifier = Modifier.fillMaxSize()) {
            val fill = if (isAmbient) Color.Black else palette.podFill
            val strokeW = 1.25.dp.toPx()
            pods.forEach { pod ->
                val path = buildSixPodPath(pod.slot, size)
                val border = if (isAmbient) Color(0xFF3A4A54) else (pod.borderAccent ?: palette.podBorder)
                drawPath(path = path, color = fill)
                drawPath(
                    path = path,
                    color = border,
                    style = Stroke(width = strokeW, join = StrokeJoin.Round),
                )
            }
        }

        pods.forEach { pod ->
            val row = rowSpecFor(pod.slot)
            val signX = when (pod.slot) {
                HudPodSlot.TOP_RIGHT, HudPodSlot.MID_RIGHT, HudPodSlot.BOT_RIGHT -> 1f
                else -> -1f
            }
            val offsetX = dim * (signX * row.centroidDx / 450f)
            val offsetY = dim * (row.centroidDy / 450f)

            val iconColor = if (isAmbient) palette.iconTint.copy(alpha = 0.45f) else palette.iconTint
            val labelColor = if (isAmbient) palette.textSecondary.copy(alpha = 0.42f) else palette.textSecondary
            val baseValueColor = pod.valueColor ?: palette.textPrimary
            val valueColor = if (isAmbient) baseValueColor.copy(alpha = 0.55f) else baseValueColor

            val labelStyle = if (row.isBottomSmall) SuitLinkHudText.miniLabel else SuitLinkHudText.podLabel
            val valueStyle = when {
                row.isBottomSmall && pod.compactValue -> SuitLinkHudText.miniValue
                row.isBottomSmall || pod.compactValue -> SuitLinkHudText.podValueCompact
                else -> SuitLinkHudText.podValue
            }
            val iconSize = if (row.isBottomSmall) 10.dp else 11.dp

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.Center)
                    .offset(x = offsetX, y = offsetY)
                    .size(width = row.boxWidthDp.dp, height = row.boxHeightDp.dp),
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(if (row.isBottomSmall) 1.dp else 2.dp, Alignment.CenterVertically),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (pod.iconRes != null) {
                            Icon(
                                painter = painterResource(pod.iconRes),
                                contentDescription = null,
                                tint = iconColor,
                                modifier = Modifier.size(iconSize),
                            )
                        }
                        Text(
                            text = pod.label,
                            style = labelStyle,
                            color = labelColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = pod.valueText,
                        style = valueStyle,
                        color = valueColor,
                        maxLines = 1,
                        textAlign = TextAlign.Center,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * Curved 12 o'clock section header placed between the 330.25° and 29.75° framing brackets.
 */
@Composable
fun SuitLinkCurvedHeader(
    title: String,
    isEmergency: Boolean,
    isAmbient: Boolean,
    modifier: Modifier = Modifier,
) {
    val palette = LocalSuitLinkPalette.current
    val color = when {
        isEmergency && !isAmbient -> palette.hazard
        isAmbient -> palette.accentSecondary.copy(alpha = 0.35f)
        else -> palette.accentSecondary
    }
    CurvedLayout(modifier = modifier.fillMaxSize()) {
        curvedText(
            text = title,
            color = color,
            fontFamily = ChakraPetchFontFamily,
            fontWeight = FontWeight.Bold,
            style = SuitLinkHudText.curvedHeader,
            modifier = CurvedModifier.padding(radial = 8.dp),
            maxSweepAngle = 62f,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Compact beveled secondary telemetry pill for Location tab Law & CrimeStat cards.
 */
@Composable
fun SuitLinkMiniPill(
    label: String,
    value: String,
    accentColor: Color,
    isAmbient: Boolean,
    modifier: Modifier = Modifier,
) {
    val palette = LocalSuitLinkPalette.current
    val shape = RoundedCornerShape(8.dp)
    val bg = if (isAmbient) Color.Black else palette.podFill
    val border = if (isAmbient) Color(0xFF3A4A54) else accentColor.copy(alpha = 0.78f)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clip(shape)
            .background(bg, shape)
            .border(1.dp, border, shape)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Text(
            text = label,
            style = SuitLinkHudText.miniLabel,
            color = if (isAmbient) palette.textSecondary.copy(alpha = 0.40f) else palette.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = value,
            style = SuitLinkHudText.miniValue,
            color = if (isAmbient) accentColor.copy(alpha = 0.50f) else accentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Dynamic pilot status footer matching the watch face bottom slot: `<person icon> <USERNAME> // <STATUS>`.
 */
@Composable
fun SuitLinkPilotFooter(
    pilotHandle: String,
    statusText: String,
    isAmbient: Boolean,
    modifier: Modifier = Modifier,
) {
    val palette = LocalSuitLinkPalette.current
    val textColor = if (isAmbient) palette.textMuted.copy(alpha = 0.35f) else palette.textMuted
    val iconColor = if (isAmbient) palette.accent.copy(alpha = 0.35f) else palette.accent

    Row(
        horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_complication_player),
            contentDescription = null,
            tint = iconColor,
            modifier = Modifier.size(9.dp),
        )
        Text(
            text = "$pilotHandle // $statusText",
            style = SuitLinkHudText.footer,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
