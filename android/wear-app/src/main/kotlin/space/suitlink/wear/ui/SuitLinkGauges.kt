package space.suitlink.wear.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas as ComposeCanvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.ParentDataModifierNode
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.CurvedAlignment
import androidx.wear.compose.foundation.CurvedDirection
import androidx.wear.compose.foundation.CurvedLayout
import androidx.wear.compose.foundation.CurvedModifier
import androidx.wear.compose.foundation.curvedComposable
import androidx.wear.compose.foundation.padding
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.curvedText
import space.suitlink.wear.R
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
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
    val animatedHeartRateBpm: Int? = null,
    val progressFraction: Float? = null,
    val progressColor: Color? = null,
)

internal data class PodRowSpec(
    val yTop: Double,
    val yBot: Double,
    val centroidDx: Float,
    val centroidDy: Float,
    val boxWidthPx: Float,
    val boxHeightPx: Float,
    val isBottomSmall: Boolean,
)

internal fun rowSpecFor(slot: HudPodSlot): PodRowSpec = when (slot) {
    HudPodSlot.TOP_LEFT, HudPodSlot.TOP_RIGHT -> PodRowSpec(
        yTop = 78.0,
        yBot = 164.0,
        // `94×59` at (74, -102) has corners at y=93.0 and y=152.5 (outside ribbon y-span 94..148),
        // `rOuter=178.70 <= 180.0` (wall clearance 7.30) and `spineClearance=4.23 >= 4.0`.
        centroidDx = 74.0f,
        centroidDy = -102.0f,
        boxWidthPx = 94f,
        boxHeightPx = 59f,
        isBottomSmall = false,
    )
    HudPodSlot.MID_LEFT, HudPodSlot.MID_RIGHT -> PodRowSpec(
        yTop = 175.0,
        yBot = 263.0,
        centroidDx = 102.0f,
        centroidDy = -3.5f,
        boxWidthPx = 128f,
        boxHeightPx = 62f,
        isBottomSmall = false,
    )
    HudPodSlot.BOT_LEFT, HudPodSlot.BOT_RIGHT -> PodRowSpec(
        yTop = 274.0,
        yBot = 346.0,
        // Bottom row has no outer-arc progress ribbon (`rOuter=176.95 <= 178.5`, wall=9.05, spine=10.77).
        centroidDx = 87.0f,
        centroidDy = 85.5f,
        boxWidthPx = 104f,
        boxHeightPx = 48f,
        isBottomSmall = true,
    )
}

/**
 * Returns the content placement box for a six-pod slot.
 * No-ribbon pods clear `rOuter <= 178.5` (wall >= 7.5) and `spineClearance >= 4.0`:
 * - `TOP`: `dx = 75.0, dy = -101.5, 94 × 52` (`rOuter = 176.47`, `spine = 5.65`)
 * - `MID`: `dx = 106.5, dy = -3.8, 128 × 62` (`rOuter = 173.96`, `spine = 15.40`)
 * - `BOT`: `dx = 88.25, dy = 86.25, 104 × 48` (`rOuter = 178.40`, `spine = 12.10`)
 */
internal fun contentSlotSpecFor(slot: HudPodSlot, hasProgressRibbon: Boolean): PodRowSpec = when {
    !hasProgressRibbon && (slot == HudPodSlot.TOP_LEFT || slot == HudPodSlot.TOP_RIGHT) -> PodRowSpec(
        yTop = 78.0,
        yBot = 164.0,
        centroidDx = 75.0f,
        centroidDy = -101.5f,
        boxWidthPx = 94f,
        boxHeightPx = 52f,
        isBottomSmall = false,
    )
    !hasProgressRibbon && (slot == HudPodSlot.MID_LEFT || slot == HudPodSlot.MID_RIGHT) -> PodRowSpec(
        yTop = 175.0,
        yBot = 263.0,
        centroidDx = 106.5f,
        centroidDy = -3.8f,
        boxWidthPx = 128f,
        boxHeightPx = 62f,
        isBottomSmall = false,
    )
    !hasProgressRibbon && (slot == HudPodSlot.BOT_LEFT || slot == HudPodSlot.BOT_RIGHT) -> PodRowSpec(
        yTop = 274.0,
        yBot = 346.0,
        centroidDx = 88.25f,
        centroidDy = 86.25f,
        boxWidthPx = 104f,
        boxHeightPx = 48f,
        isBottomSmall = true,
    )
    else -> rowSpecFor(slot)
}

private data class BackdropCacheKey(
    val widthPx: Int,
    val heightPx: Int,
    val isAmbient: Boolean,
    val showReticle: Boolean,
    val radialCenterArgb: Int,
    val radialMidArgb: Int,
    val dotColorArgb: Int,
    val reticleTickArgb: Int,
)

private const val MAX_BACKDROP_CACHE_ENTRIES = 6
private val backdropCache = object : LinkedHashMap<BackdropCacheKey, ImageBitmap>(MAX_BACKDROP_CACHE_ENTRIES, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<BackdropCacheKey, ImageBitmap>?): Boolean =
        size > MAX_BACKDROP_CACHE_ENTRIES
}

private fun getOrRenderBackdropBitmap(
    key: BackdropCacheKey,
    palette: SuitLinkPalette,
    density: Density,
    layoutDirection: LayoutDirection,
): ImageBitmap {
    synchronized(backdropCache) {
        backdropCache[key]?.let { return it }
    }

    val bitmap = ImageBitmap(key.widthPx, key.heightPx, ImageBitmapConfig.Argb8888)
    val canvas = ComposeCanvas(bitmap)
    val size = Size(key.widthPx.toFloat(), key.heightPx.toFloat())

    CanvasDrawScope().draw(density, layoutDirection, canvas, size) {
        drawRect(color = Color.Black)

        val cx = size.width / 2f
        val cy = size.height / 2f
        val half = minOf(size.width, size.height) / 2f
        val rMax = half * 0.88f

        if (!key.isAmbient) {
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

        if (key.showReticle) {
            // Horizontal 9h & 3h reticle ticks matching watchface.xml;
            // 12h & 6h framing brackets are rendered dynamically around curved header/footer text.
            val tickColor = if (key.isAmbient) palette.reticleTick.copy(alpha = 0.24f) else palette.reticleTick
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
        }
    }

    synchronized(backdropCache) {
        backdropCache[key] = bitmap
    }
    return bitmap
}

private data class HudSlotParentData(
    val offsetXFrac: Float,
    val offsetYFrac: Float,
    val widthFrac: Float?,
    val heightFrac: Float?,
)

private class HudSlotNode(
    var offsetXFrac: Float,
    var offsetYFrac: Float,
    var widthFrac: Float?,
    var heightFrac: Float?,
) : Modifier.Node(), ParentDataModifierNode {
    override fun Density.modifyParentData(parentData: Any?): Any =
        HudSlotParentData(offsetXFrac, offsetYFrac, widthFrac, heightFrac)
}

private data class HudSlotElement(
    val offsetXFrac: Float,
    val offsetYFrac: Float,
    val widthFrac: Float?,
    val heightFrac: Float?,
) : ModifierNodeElement<HudSlotNode>() {
    override fun create(): HudSlotNode = HudSlotNode(offsetXFrac, offsetYFrac, widthFrac, heightFrac)
    override fun update(node: HudSlotNode) {
        node.offsetXFrac = offsetXFrac
        node.offsetYFrac = offsetYFrac
        node.widthFrac = widthFrac
        node.heightFrac = heightFrac
    }
    override fun InspectorInfo.inspectableProperties() {
        name = "hudSlot"
        properties["offsetXFrac"] = offsetXFrac
        properties["offsetYFrac"] = offsetYFrac
        properties["widthFrac"] = widthFrac
        properties["heightFrac"] = heightFrac
    }
}

private fun Modifier.hudSlot(
    offsetXFrac: Float = 0f,
    offsetYFrac: Float = 0f,
    widthFrac: Float? = null,
    heightFrac: Float? = null,
): Modifier = this then HudSlotElement(offsetXFrac, offsetYFrac, widthFrac, heightFrac)

/**
 * Zero-subcomposition custom layout positioning children in normalized `dim = minOf(w, h)` space.
 * Children without [hudSlot] fill the entire container at `(0, 0)`.
 */
@Composable
private fun HudNormalizedBox(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Layout(
        content = content,
        modifier = modifier.fillMaxSize(),
    ) { measurables, constraints ->
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        val dim = minOf(w, h).toFloat()

        val placed = measurables.map { measurable ->
            val slot = measurable.parentData as? HudSlotParentData
            val childConstraints = when {
                slot == null -> constraints
                slot.widthFrac != null && slot.heightFrac != null -> Constraints.fixed(
                    width = (dim * slot.widthFrac).roundToInt().coerceAtLeast(0),
                    height = (dim * slot.heightFrac).roundToInt().coerceAtLeast(0),
                )
                else -> constraints.copy(minWidth = 0, minHeight = 0)
            }
            slot to measurable.measure(childConstraints)
        }

        layout(w, h) {
            placed.forEach { (slot, placeable) ->
                if (slot == null) {
                    placeable.placeRelative(0, 0)
                } else {
                    val cx = (w / 2f + dim * slot.offsetXFrac).roundToInt()
                    val cy = (h / 2f + dim * slot.offsetYFrac).roundToInt()
                    placeable.placeRelative(cx - placeable.width / 2, cy - placeable.height / 2)
                }
            }
        }
    }
}

/**
 * Lightweight 9h & 3h horizontal reticle ticks matching `watchface.xml`, drawn without
 * duplicating the full backdrop `ImageBitmap`.
 */
@Composable
fun SuitLinkSideReticleTicks(
    isAmbient: Boolean,
    modifier: Modifier = Modifier,
) {
    val palette = LocalSuitLinkPalette.current
    Box(
        modifier = modifier
            .fillMaxSize()
            .drawBehind {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val half = minOf(size.width, size.height) / 2f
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
            },
    )
}

/**
 * Full-screen SuitLink OLED backdrop for the watch app (no bezel side gauges):
 * radial depth glow (`radialCenter` -> `radialMid` -> `#000000`), radially fading
 * 16px-pitch dot-matrix grid, and optional 9h/3h reticle ticks — cached into a shared
 * offscreen `ImageBitmap` so every frame blits a single GPU texture.
 */
@Composable
fun SuitLinkBackdrop(
    isAmbient: Boolean,
    modifier: Modifier = Modifier,
    showReticle: Boolean = true,
) {
    val palette = LocalSuitLinkPalette.current
    val density = LocalDensity.current

    Box(
        modifier = modifier
            .fillMaxSize()
            .drawWithCache {
                val wPx = size.width.toInt().coerceAtLeast(1)
                val hPx = size.height.toInt().coerceAtLeast(1)
                val key = BackdropCacheKey(
                    widthPx = wPx,
                    heightPx = hPx,
                    isAmbient = isAmbient,
                    showReticle = showReticle,
                    radialCenterArgb = palette.radialCenter.toArgb(),
                    radialMidArgb = palette.radialMid.toArgb(),
                    dotColorArgb = palette.dotColor.toArgb(),
                    reticleTickArgb = palette.reticleTick.toArgb(),
                )
                val bitmap = getOrRenderBackdropBitmap(key, palette, density, layoutDirection)
                onDrawBehind {
                    drawImage(bitmap)
                }
            },
    )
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
 * expressive concave inner spine `rIn = 520.0`, generous rounded fillets `fOut = fIn = 14.0`).
 */
internal fun buildSixPodVertices(slot: HudPodSlot): List<Pair<Double, Double>> {
    val row = rowSpecFor(slot)
    val cx = 225.0
    val cy = 225.0
    val rOut = 186.0
    val rIn = 520.0
    val cxIn = 219.0 + sqrt(rIn * rIn - 149.0 * 149.0)
    val fOut = 14.0
    val fIn = 14.0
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

    val pts = ArrayList<Pair<Double, Double>>(92)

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
    appendArc(xcOT, ycOT, fOut, aOtStart, aOtStart + shortestDelta(aOtStart, aOtEnd, ccwInScreen = true), 12)

    // 2. Outer concentric arc (OT -> OB, CCW visually — handles ±π branch cut for Row 1)
    val aOuterStart = aOtEnd
    val aOuterEnd = atan2(ycOB - cy, xcOB - cx)
    appendArc(cx, cy, rOut, aOuterStart, aOuterStart + shortestDelta(aOuterStart, aOuterEnd, ccwInScreen = true), 22)

    // 3. Outer-bottom fillet (outer radial -> bottom edge +90°, CCW visually)
    val aObStart = aOuterEnd
    val aObEnd = PI / 2.0
    appendArc(xcOB, ycOB, fOut, aObStart, aObStart + shortestDelta(aObStart, aObEnd, ccwInScreen = true), 12)

    // 4. Inner-bottom fillet (bottom edge +90° -> toward inner arc center, CCW visually)
    val aIbStart = PI / 2.0
    val aIbEnd = atan2(cy - ycIB, cxIn - xcIB)
    appendArc(xcIB, ycIB, fIn, aIbStart, aIbStart + shortestDelta(aIbStart, aIbEnd, ccwInScreen = true), 12)

    // 5. Inner concave arc (IB -> IT around (cxIn, cy), CW visually in y-down)
    val aInnerStart = atan2(ycIB - cy, xcIB - cxIn)
    val aInnerEnd = atan2(ycIT - cy, xcIT - cxIn)
    appendArc(cxIn, cy, rIn, aInnerStart, aInnerStart + shortestDelta(aInnerStart, aInnerEnd, ccwInScreen = false), 16)

    // 6. Inner-top fillet (toward inner arc center -> top edge -90°, CCW visually)
    val aItStart = atan2(cy - ycIT, cxIn - xcIT)
    val aItEnd = -PI / 2.0
    appendArc(xcIT, ycIT, fIn, aItStart, aItStart + shortestDelta(aItStart, aItEnd, ccwInScreen = true), 12)

    val signX = when (slot) {
        HudPodSlot.TOP_RIGHT, HudPodSlot.MID_RIGHT, HudPodSlot.BOT_RIGHT -> -1.0
        else -> 1.0
    }
    return pts.map { (px, py) -> (cx + (px - cx) * signX) to py }
}

private const val POD_OUTER_ARC_RADIUS = 178.5
private const val POD_OUTER_ARC_Y_TRIM = 16.0

/**
 * Returns `(startAngleDeg, sweepAngleDeg)` for an embedded outer-arc progress ribbon
 * sitting concentrically inside the pod's outer bezel curve (`rArc = 178.5`).
 * Sweeps upward from the bottom of the pod on both left and right columns.
 */
internal fun computePodOuterArcAngles(slot: HudPodSlot): Pair<Float, Float> {
    val row = rowSpecFor(slot)
    val cy = 225.0
    val yTopTrim = (row.yTop + POD_OUTER_ARC_Y_TRIM).coerceAtMost((row.yTop + row.yBot) / 2.0 - 1.0)
    val yBotTrim = (row.yBot - POD_OUTER_ARC_Y_TRIM).coerceAtLeast((row.yTop + row.yBot) / 2.0 + 1.0)
    val dyTop = yTopTrim - cy
    val dyBot = yBotTrim - cy
    val dxTopAbs = sqrt((POD_OUTER_ARC_RADIUS * POD_OUTER_ARC_RADIUS - dyTop * dyTop).coerceAtLeast(0.0))
    val dxBotAbs = sqrt((POD_OUTER_ARC_RADIUS * POD_OUTER_ARC_RADIUS - dyBot * dyBot).coerceAtLeast(0.0))

    val isRight = when (slot) {
        HudPodSlot.TOP_RIGHT, HudPodSlot.MID_RIGHT, HudPodSlot.BOT_RIGHT -> true
        else -> false
    }
    val xSign = if (isRight) 1.0 else -1.0
    val startRad = atan2(dyBot, xSign * dxBotAbs)
    val endRad = atan2(dyTop, xSign * dxTopAbs)
    var deltaRad = endRad - startRad
    while (deltaRad > PI) deltaRad -= 2.0 * PI
    while (deltaRad < -PI) deltaRad += 2.0 * PI
    // Screen y-down: left column sweeps upward clockwise (+delta); right column counter-clockwise (-delta).
    if (!isRight && deltaRad < 0.0) deltaRad += 2.0 * PI
    if (isRight && deltaRad > 0.0) deltaRad -= 2.0 * PI

    val startDeg = Math.toDegrees(startRad).toFloat()
    val sweepDeg = Math.toDegrees(deltaRad).toFloat()
    return startDeg to sweepDeg
}

private val cachedSixPodVerticesBySlot: Map<HudPodSlot, List<Pair<Double, Double>>> by lazy {
    HudPodSlot.entries.associateWith { buildSixPodVertices(it) }
}

private val cachedLocationHeroVertices: List<Pair<Double, Double>> by lazy {
    buildFullWidthBezelPodVertices(yTop = 90.0, yBot = 194.0, fillet = 16.0, topCapRadius = 700.0)
}

private val cachedLocationContractVertices: List<Pair<Double, Double>> by lazy {
    buildFullWidthBezelPodVertices(yTop = 286.0, yBot = 356.0, fillet = 14.0, bottomCapRadius = 700.0)
}

private val cachedLocationWingLeftVertices: List<Pair<Double, Double>> by lazy {
    buildLocationWingPodVertices(isRight = false)
}

private val cachedLocationWingRightVertices: List<Pair<Double, Double>> by lazy {
    buildLocationWingPodVertices(isRight = true)
}

private val cachedSystemStatusVertices: List<Pair<Double, Double>> by lazy {
    buildFullWidthBezelPodVertices(yTop = 148.0, yBot = 302.0, fillet = 18.0)
}

fun buildSixPodPath(slot: HudPodSlot, canvasSize: Size): Path =
    verticesToScaledPath(cachedSixPodVerticesBySlot.getValue(slot), canvasSize)

/**
 * Shared C1-smooth vertex generator in normalized `450 × 450` space for full-width
 * bezel-conforming curved pods (Location Hero, Location Contract, and System Status).
 * Supports optional concentric convex [topCapRadius] / [bottomCapRadius] caps with
 * closed-form two-circle C1 fillet tangency.
 */
private fun buildFullWidthBezelPodVertices(
    yTop: Double,
    yBot: Double,
    rOut: Double = 186.0,
    fillet: Double = 8.0,
    topCapRadius: Double? = null,
    bottomCapRadius: Double? = null,
): List<Pair<Double, Double>> {
    val cx = 225.0
    val cy = 225.0
    val leftHalf = ArrayList<Pair<Double, Double>>(64)

    fun appendArc(target: MutableList<Pair<Double, Double>>, ccx: Double, ccy: Double, r: Double, aStart: Double, aEnd: Double, steps: Int) {
        for (i in 0..steps) {
            val a = aStart + (aEnd - aStart) * (i.toDouble() / steps)
            target.add((ccx + r * cos(a)) to (ccy + r * sin(a)))
        }
    }

    fun shortestDelta(from: Double, to: Double, ccwInScreen: Boolean): Double {
        var d = to - from
        while (d > PI) d -= 2.0 * PI
        while (d < -PI) d += 2.0 * PI
        if (ccwInScreen && d > 0) d -= 2.0 * PI
        if (!ccwInScreen && d < 0) d += 2.0 * PI
        return d
    }

    // 1. Top edge / concentric curved top cap + left-top fillet
    val aOuterStart: Double
    if (topCapRadius != null) {
        val cyCap = yTop + topCapRadius
        val d = cyCap - cy
        val r1 = rOut - fillet
        val r2 = topCapRadius - fillet
        val dy = (d * d + r1 * r1 - r2 * r2) / (2.0 * d)
        val ycLT = cy + dy
        val xcLT = cx - sqrt((r1 * r1 - dy * dy).coerceAtLeast(0.0))

        val aCapStart = -PI / 2.0
        val aCapEnd = atan2(ycLT - cyCap, xcLT - cx)
        appendArc(leftHalf, cx, cyCap, topCapRadius, aCapStart, aCapStart + shortestDelta(aCapStart, aCapEnd, ccwInScreen = true), 14)

        val aLtEnd = atan2(ycLT - cy, xcLT - cx)
        appendArc(leftHalf, xcLT, ycLT, fillet, aCapEnd, aCapEnd + shortestDelta(aCapEnd, aLtEnd, ccwInScreen = true), 12)
        aOuterStart = aLtEnd
    } else {
        val ycLT = yTop + fillet
        val xcLT = cx - sqrt((rOut - fillet) * (rOut - fillet) - (cy - ycLT) * (cy - ycLT))
        val aLtStart = -PI / 2.0
        val aLtEnd = atan2(ycLT - cy, xcLT - cx)
        appendArc(leftHalf, xcLT, ycLT, fillet, aLtStart, aLtStart + shortestDelta(aLtStart, aLtEnd, ccwInScreen = true), 12)
        aOuterStart = aLtEnd
    }

    // 2. Left outer concentric arc + left-bottom fillet + bottom edge / concentric curved bottom cap
    if (bottomCapRadius != null) {
        val cyCap = yBot - bottomCapRadius
        val d = cy - cyCap
        val r1 = rOut - fillet
        val r2 = bottomCapRadius - fillet
        val dyFromCy = -(d * d + r1 * r1 - r2 * r2) / (2.0 * d)
        val ycLB = cy + dyFromCy
        val xcLB = cx - sqrt((r1 * r1 - dyFromCy * dyFromCy).coerceAtLeast(0.0))

        val aOuterEnd = atan2(ycLB - cy, xcLB - cx)
        appendArc(leftHalf, cx, cy, rOut, aOuterStart, aOuterStart + shortestDelta(aOuterStart, aOuterEnd, ccwInScreen = true), 26)

        val aLbEnd = atan2(ycLB - cyCap, xcLB - cx)
        appendArc(leftHalf, xcLB, ycLB, fillet, aOuterEnd, aOuterEnd + shortestDelta(aOuterEnd, aLbEnd, ccwInScreen = true), 12)

        val aCapEnd = PI / 2.0
        appendArc(leftHalf, cx, cyCap, bottomCapRadius, aLbEnd, aLbEnd + shortestDelta(aLbEnd, aCapEnd, ccwInScreen = true), 14)
    } else {
        val ycLB = yBot - fillet
        val xcLB = cx - sqrt((rOut - fillet) * (rOut - fillet) - (cy - ycLB) * (cy - ycLB))
        val aOuterEnd = atan2(ycLB - cy, xcLB - cx)
        appendArc(leftHalf, cx, cy, rOut, aOuterStart, aOuterStart + shortestDelta(aOuterStart, aOuterEnd, ccwInScreen = true), 26)

        val aLbEnd = PI / 2.0
        appendArc(leftHalf, xcLB, ycLB, fillet, aOuterEnd, aOuterEnd + shortestDelta(aOuterEnd, aLbEnd, ccwInScreen = true), 12)
    }

    // Mirror left half in reverse order for exact symmetry across x = 225.0
    val rightHalf = leftHalf.asReversed().map { (px, py) -> (450.0 - px) to py }
    return ArrayList<Pair<Double, Double>>(leftHalf.size + rightHalf.size).apply {
        addAll(leftHalf)
        addAll(rightHalf)
    }
}

/**
 * Computes exact C1-smooth vertex loop in normalized `450 × 450` space for the full-width
 * top Location Hero Pod (`R_outer = 186.0`, `y = 90..194`, `f = 16.0`, `topCapRadius = 700.0`).
 */
internal fun buildLocationHeroPodVertices(): List<Pair<Double, Double>> =
    buildFullWidthBezelPodVertices(yTop = 90.0, yBot = 194.0, fillet = 16.0, topCapRadius = 700.0)

/**
 * Computes exact C1-smooth vertex loop in normalized `450 × 450` space for the bottom
 * Location Contract Pod (`R_outer = 186.0`, `y = 286..356`, `f = 14.0`, `bottomCapRadius = 700.0`).
 */
internal fun buildLocationContractPodVertices(): List<Pair<Double, Double>> =
    buildFullWidthBezelPodVertices(yTop = 286.0, yBot = 356.0, fillet = 14.0, bottomCapRadius = 700.0)

fun buildLocationContractPodPath(canvasSize: Size): Path =
    verticesToScaledPath(cachedLocationContractVertices, canvasSize)

/**
 * Computes exact C1-smooth vertex loop in normalized `450 × 450` space for the wide
 * middle Location wing pods (`R_outer = 186.0`, `y = 204..276`, `xInner = 219.0`, `f = 15.0`).
 */
internal fun buildLocationWingPodVertices(isRight: Boolean): List<Pair<Double, Double>> {
    val cx = 225.0
    val cy = 225.0
    val rOut = 186.0
    val xInner = 219.0
    val f = 15.0
    val yTop = 204.0
    val yBot = 276.0

    val ycOT = yTop + f
    val xcOT = cx - sqrt((rOut - f) * (rOut - f) - (cy - ycOT) * (cy - ycOT))
    val ycOB = yBot - f
    val xcOB = cx - sqrt((rOut - f) * (rOut - f) - (cy - ycOB) * (cy - ycOB))
    val xcIT = xInner - f
    val ycIT = yTop + f
    val xcIB = xInner - f
    val ycIB = yBot - f

    val pts = ArrayList<Pair<Double, Double>>(64)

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
        if (ccwInScreen && d > 0) d -= 2.0 * PI
        if (!ccwInScreen && d < 0) d += 2.0 * PI
        return d
    }

    // 1. Outer-top fillet (-90° -> outer radial tangent)
    val aOtStart = -PI / 2.0
    val aOtEnd = atan2(ycOT - cy, xcOT - cx)
    appendArc(xcOT, ycOT, f, aOtStart, aOtStart + shortestDelta(aOtStart, aOtEnd, ccwInScreen = true), 10)

    // 2. Outer concentric arc (handles ±π branch cut across y = 225)
    val aObStart = atan2(ycOB - cy, xcOB - cx)
    appendArc(cx, cy, rOut, aOtEnd, aOtEnd + shortestDelta(aOtEnd, aObStart, ccwInScreen = true), 20)

    // 3. Outer-bottom fillet (outer tangent -> +90°)
    val aObEnd = PI / 2.0
    appendArc(xcOB, ycOB, f, aObStart, aObStart + shortestDelta(aObStart, aObEnd, ccwInScreen = true), 10)

    // 4. Inner-bottom fillet (+90° -> 0° vertical inner edge)
    appendArc(xcIB, ycIB, f, PI / 2.0, 0.0, 10)

    // 5. Inner-top fillet (0° vertical inner edge -> -90° top edge)
    appendArc(xcIT, ycIT, f, 0.0, -PI / 2.0, 10)

    return if (isRight) pts.map { (px, py) -> (450.0 - px) to py } else pts
}

private fun verticesToScaledPath(verts: List<Pair<Double, Double>>, canvasSize: Size): Path {
    val scale = minOf(canvasSize.width, canvasSize.height) / 450.0
    val midX = canvasSize.width / 2.0
    val midY = canvasSize.height / 2.0
    val path = Path()
    verts.forEachIndexed { idx, (px, py) ->
        val sx = (midX + (px - 225.0) * scale).toFloat()
        val sy = (midY + (py - 225.0) * scale).toFloat()
        if (idx == 0) path.moveTo(sx, sy) else path.lineTo(sx, sy)
    }
    path.close()
    return path
}

fun buildLocationHeroPodPath(canvasSize: Size): Path =
    verticesToScaledPath(cachedLocationHeroVertices, canvasSize)

fun buildLocationWingPodPath(isRight: Boolean, canvasSize: Size): Path =
    verticesToScaledPath(if (isRight) cachedLocationWingRightVertices else cachedLocationWingLeftVertices, canvasSize)

/**
 * Spatial Location tab layout matching Stitch `"Suitlink Location Tab (Redesigned)"`:
 * - Top full-width curved-shoulder Hero Pod (`y = 90..194`) with meta line + scrolling marquee
 * - Middle wide curved-outer-edge wing pods (`y = 204..276`) for Law/Armistice and CrimeStat
 * - Bottom rounded Tracked Contract pill (`x = 88..362`, `y = 286..356`)
 */
@Composable
fun SuitLinkLocationLayout(
    showLocation: Boolean,
    headerMeta: String,
    localTitle: String,
    showLaw: Boolean,
    lawLabel: String,
    lawValue: String,
    lawAccentColor: Color,
    showCrime: Boolean,
    crimeValue: String,
    crimeAccentColor: Color,
    showContract: Boolean,
    contractTitle: String?,
    contractObjective: String?,
    isAmbient: Boolean,
    modifier: Modifier = Modifier,
    isPageActive: Boolean = true,
) {
    val palette = LocalSuitLinkPalette.current
    val fill = if (isAmbient) Color.Black else palette.podFill
    val ambientBorder = palette.ambientBorder
    val heroBorder = if (isAmbient) ambientBorder else palette.podBorder
    val lawBorder = if (isAmbient) ambientBorder else if (lawAccentColor == palette.textMuted) palette.podBorder else lawAccentColor
    val crimeBorder = if (isAmbient) ambientBorder else if (crimeAccentColor == palette.textMuted) palette.podBorder else crimeAccentColor
    val contractBorder = if (isAmbient) ambientBorder else palette.podBorder
    val animateMarquee = !isAmbient && isPageActive

    HudNormalizedBox(modifier = modifier) {
        // Draw all curved pod fills/strokes with cached Paths so marquee frames never re-allocate.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawWithCache {
                    val heroPath = if (showLocation) buildLocationHeroPodPath(size) else null
                    val leftWingPath = if (showLaw) buildLocationWingPodPath(isRight = false, size) else null
                    val rightWingPath = if (showCrime) buildLocationWingPodPath(isRight = true, size) else null
                    val contractPath = if (showContract && contractTitle != null) buildLocationContractPodPath(size) else null
                    val podStroke = Stroke(width = 1.25.dp.toPx(), join = StrokeJoin.Round)
                    val contractStroke = Stroke(width = 1.15.dp.toPx(), join = StrokeJoin.Round)

                    onDrawBehind {
                        heroPath?.let { path ->
                            drawPath(path = path, color = fill)
                            drawPath(path = path, color = heroBorder, style = podStroke)
                        }
                        leftWingPath?.let { path ->
                            drawPath(path = path, color = fill)
                            drawPath(path = path, color = lawBorder, style = podStroke)
                        }
                        rightWingPath?.let { path ->
                            drawPath(path = path, color = fill)
                            drawPath(path = path, color = crimeBorder, style = podStroke)
                        }
                        contractPath?.let { path ->
                            drawPath(path = path, color = fill)
                            drawPath(path = path, color = contractBorder, style = contractStroke)
                        }
                    }
                },
        )

        // Row 1: Location Hero Pod text overlays
        if (showLocation) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(2.5.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.hudSlot(
                    offsetYFrac = (119.5f - 225f) / 450f,
                    widthFrac = 240f / 450f,
                    heightFrac = 28f / 450f,
                ),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_complication_location),
                    contentDescription = null,
                    tint = if (isAmbient) palette.iconTint.copy(alpha = 0.45f) else palette.iconTint,
                    modifier = Modifier.size(9.dp),
                )
                Text(
                    text = headerMeta.ifEmpty { "LOCATION" },
                    style = SuitLinkHudText.podLabel,
                    color = if (isAmbient) palette.textSecondary.copy(alpha = 0.42f) else palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .hudSlot(
                        offsetYFrac = (161.5f - 225f) / 450f,
                        widthFrac = 276f / 450f,
                        heightFrac = 42f / 450f,
                    )
                    .then(
                        if (animateMarquee) {
                            Modifier
                                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                                .drawWithContent {
                                    drawContent()
                                    drawRect(
                                        brush = Brush.horizontalGradient(
                                            0.00f to Color.Transparent,
                                            0.06f to Color.Black,
                                            0.94f to Color.Black,
                                            1.00f to Color.Transparent,
                                        ),
                                        blendMode = BlendMode.DstIn,
                                    )
                                }
                        } else {
                            Modifier
                        },
                    ),
            ) {
                Text(
                    text = localTitle,
                    style = SuitLinkHudText.locationHero,
                    color = if (isAmbient) palette.textHero.copy(alpha = 0.55f) else palette.textHero,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = if (animateMarquee) TextOverflow.Clip else TextOverflow.Ellipsis,
                    modifier = if (animateMarquee) {
                        Modifier.basicMarquee(
                            iterations = Int.MAX_VALUE,
                            initialDelayMillis = 1500,
                            velocity = 28.dp,
                        )
                    } else {
                        Modifier
                    },
                )
            }
        }

        // Row 2: Wide curved-outer-edge wing pods (Law/Armistice & CrimeStat)
        if (showLaw) {
            LocationWingContent(
                label = lawLabel,
                value = lawValue,
                accentColor = lawAccentColor,
                isAmbient = isAmbient,
                modifier = Modifier.hudSlot(
                    offsetXFrac = (131f - 225f) / 450f,
                    offsetYFrac = (241.25f - 225f) / 450f,
                    widthFrac = 146f / 450f,
                    heightFrac = 54f / 450f,
                ),
            )
        }
        if (showCrime) {
            LocationWingContent(
                label = "CRIME",
                value = crimeValue,
                accentColor = crimeAccentColor,
                isAmbient = isAmbient,
                modifier = Modifier.hudSlot(
                    offsetXFrac = (319f - 225f) / 450f,
                    offsetYFrac = (241.25f - 225f) / 450f,
                    widthFrac = 146f / 450f,
                    heightFrac = 54f / 450f,
                ),
            )
        }

        // Row 3: Curved Tracked Contract Pod
        if (showContract && contractTitle != null) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
                modifier = Modifier.hudSlot(
                    offsetYFrac = (320.25f - 225f) / 450f,
                    widthFrac = 204f / 450f,
                    heightFrac = 54f / 450f,
                ),
            ) {
                Text(
                    text = contractTitle,
                    style = SuitLinkHudText.contractTitle,
                    color = if (isAmbient) palette.textPrimary.copy(alpha = 0.50f) else palette.textPrimary,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!contractObjective.isNullOrBlank()) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (animateMarquee) {
                                    Modifier
                                        .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                                        .drawWithContent {
                                            drawContent()
                                            drawRect(
                                                brush = Brush.horizontalGradient(
                                                    0.00f to Color.Transparent,
                                                    0.08f to Color.Black,
                                                    0.92f to Color.Black,
                                                    1.00f to Color.Transparent,
                                                ),
                                                blendMode = BlendMode.DstIn,
                                            )
                                        }
                                } else {
                                    Modifier
                                },
                            ),
                    ) {
                        Text(
                            text = contractObjective,
                            style = SuitLinkHudText.contractObjective,
                            color = if (isAmbient) palette.accentSecondary.copy(alpha = 0.35f) else palette.accentSecondary,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = if (animateMarquee) TextOverflow.Clip else TextOverflow.Ellipsis,
                            modifier = if (animateMarquee) {
                                Modifier.basicMarquee(
                                    iterations = Int.MAX_VALUE,
                                    initialDelayMillis = 1500,
                                    velocity = 24.dp,
                                )
                            } else {
                                Modifier
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LocationWingContent(
    label: String,
    value: String,
    accentColor: Color,
    isAmbient: Boolean,
    modifier: Modifier = Modifier,
) {
    val palette = LocalSuitLinkPalette.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
        modifier = modifier,
    ) {
        Text(
            text = label,
            style = SuitLinkHudText.wingLabel,
            color = if (isAmbient) palette.textSecondary.copy(alpha = 0.40f) else palette.textSecondary,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = value,
            style = SuitLinkHudText.wingValue,
            color = if (isAmbient) accentColor.copy(alpha = 0.50f) else accentColor,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Immutable
data class SixPodGridState(
    val pods: List<PodSlotData>,
)

@Immutable
private data class PodFrameKey(
    val slot: HudPodSlot,
    val borderAccent: Color?,
)

@Immutable
private data class PodFramesState(
    val items: List<PodFrameKey>,
)

@Composable
private fun SixPodFramesLayer(
    frames: PodFramesState,
    isAmbient: Boolean,
) {
    val palette = LocalSuitLinkPalette.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .drawWithCache {
                val fill = if (isAmbient) Color.Black else palette.podFill
                val ambientBorder = palette.ambientBorder
                val podStroke = Stroke(width = 1.25.dp.toPx(), join = StrokeJoin.Round)
                val podDraws = frames.items.map { frame ->
                    val path = buildSixPodPath(frame.slot, size)
                    val border = if (isAmbient) ambientBorder else (frame.borderAccent ?: palette.podBorder)
                    path to border
                }
                onDrawBehind {
                    podDraws.forEach { (path, border) ->
                        drawPath(path = path, color = fill)
                        drawPath(path = path, color = border, style = podStroke)
                    }
                }
            },
    )
}

@Composable
private fun SixPodArcProgressLayer(
    pods: List<PodSlotData>,
    isAmbient: Boolean,
) {
    if (isAmbient) return
    val palette = LocalSuitLinkPalette.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .drawBehind {
                val dim = minOf(size.width, size.height)
                val rArc = dim * (POD_OUTER_ARC_RADIUS.toFloat() / 450f)
                val topLeft = Offset(size.width / 2f - rArc, size.height / 2f - rArc)
                val arcSize = Size(rArc * 2f, rArc * 2f)
                val trackStroke = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
                val activeStroke = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round)
                val trackColor = palette.podBorder.copy(alpha = 0.22f)

                pods.forEach { pod ->
                    val fraction = pod.progressFraction?.coerceIn(0f, 1f) ?: return@forEach
                    val (startAngle, fullSweep) = computePodOuterArcAngles(pod.slot)
                    drawArc(
                        color = trackColor,
                        startAngle = startAngle,
                        sweepAngle = fullSweep,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = trackStroke,
                    )
                    if (fraction > 0.005f) {
                        drawArc(
                            color = pod.progressColor ?: palette.accent,
                            startAngle = startAngle,
                            sweepAngle = fullSweep * fraction,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = activeStroke,
                        )
                    }
                }
            },
    )
}

private val NarrowPodValueStyle = SuitLinkHudText.podValueCompact.copy(
    fontSize = 10.sp,
    lineHeight = 12.sp,
    letterSpacing = (-0.1).sp,
)

/**
 * Spatial 2×3 grid rendering 6 exact curved watch-face annular-sector HUD pods
 * (bottom pair visibly more compact along the lower bezel curve) with embedded
 * concentric outer-arc progress ribbons.
 * Separates geometry/border caching from live text values and avoids `BoxWithConstraints`
 * subcomposition during pager transitions.
 */
@Composable
fun SuitLinkSixPodGrid(
    pods: List<PodSlotData>,
    isAmbient: Boolean,
    modifier: Modifier = Modifier,
    isPageActive: Boolean = true,
) {
    val palette = LocalSuitLinkPalette.current
    val frames = PodFramesState(pods.map { PodFrameKey(it.slot, it.borderAccent) })

    HudNormalizedBox(modifier = modifier) {
        SixPodFramesLayer(frames = frames, isAmbient = isAmbient)
        SixPodArcProgressLayer(pods = pods, isAmbient = isAmbient)

        pods.forEach { pod ->
            val hasRibbon = pod.progressFraction != null
            val row = contentSlotSpecFor(pod.slot, hasProgressRibbon = hasRibbon)
            val signX = when (pod.slot) {
                HudPodSlot.TOP_RIGHT, HudPodSlot.MID_RIGHT, HudPodSlot.BOT_RIGHT -> 1f
                else -> -1f
            }

            val iconColor = if (isAmbient) palette.iconTint.copy(alpha = 0.45f) else palette.iconTint
            val labelColor = if (isAmbient) palette.textSecondary.copy(alpha = 0.42f) else palette.textSecondary
            val baseValueColor = pod.valueColor ?: palette.textPrimary
            val valueColor = if (isAmbient) baseValueColor.copy(alpha = 0.55f) else baseValueColor

            val labelStyle = if (row.isBottomSmall) SuitLinkHudText.miniLabel else SuitLinkHudText.podLabel
            val valueStyle = when {
                row.isBottomSmall && pod.compactValue -> SuitLinkHudText.miniValue
                !row.isBottomSmall && pod.compactValue && row.boxWidthPx < 100f && pod.valueText.length >= 9 -> NarrowPodValueStyle
                row.isBottomSmall || pod.compactValue -> SuitLinkHudText.podValueCompact
                else -> SuitLinkHudText.podValue
            }
            val iconSize = if (row.isBottomSmall) 8.5.dp else 9.dp
            val iconBoxHeight = if (row.isBottomSmall) 9.dp else 9.5.dp
            val row1OffsetX = when {
                (pod.slot == HudPodSlot.TOP_LEFT || pod.slot == HudPodSlot.TOP_RIGHT) && !hasRibbon ->
                    (signX * 4.25f).dp
                pod.slot == HudPodSlot.BOT_LEFT || pod.slot == HudPodSlot.BOT_RIGHT ->
                    (signX * if (pod.label == "GRAV" || pod.label == "TOX") 4.5f else 2.5f).dp
                else -> 0.dp
            }
            val valOffsetX = when {
                (pod.slot == HudPodSlot.TOP_LEFT || pod.slot == HudPodSlot.TOP_RIGHT) && hasRibbon ->
                    (signX * 5.6f).dp
                pod.slot == HudPodSlot.TOP_LEFT && !hasRibbon ->
                    (-8.25f).dp
                pod.slot == HudPodSlot.TOP_RIGHT && !hasRibbon ->
                    7.75f.dp
                else -> 0.dp
            }
            val valOffsetY = if (pod.slot == HudPodSlot.BOT_LEFT && pod.valueText.any { it in "gjpqy" }) {
                (-0.25).dp
            } else {
                0.dp
            }

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.hudSlot(
                    offsetXFrac = signX * row.centroidDx / 450f,
                    offsetYFrac = row.centroidDy / 450f,
                    widthFrac = row.boxWidthPx / 450f,
                    heightFrac = row.boxHeightPx / 450f,
                ),
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(if (row.isBottomSmall) 1.5.dp else 2.5.dp, Alignment.CenterVertically),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(if (row.boxWidthPx < 100f) 1.5.dp else 2.5.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = if (row1OffsetX != 0.dp) Modifier.offset(x = row1OffsetX) else Modifier,
                    ) {
                        if (pod.iconRes == R.drawable.ic_complication_heart) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.height(iconBoxHeight),
                            ) {
                                AnimatedEkgTraceIcon(
                                    bpm = pod.animatedHeartRateBpm,
                                    color = if (isAmbient) palette.iconTint.copy(alpha = 0.45f) else palette.ekgTrace,
                                    glowColor = palette.ekgGlow,
                                    isAmbient = isAmbient,
                                    isPageActive = isPageActive,
                                    modifier = Modifier
                                        .size(
                                            width = if (row.isBottomSmall) 13.dp else 15.dp,
                                            height = if (row.isBottomSmall) 7.5.dp else 8.5.dp,
                                        )
                                        .offset(y = 0.9.dp),
                                )
                            }
                        } else if (pod.iconRes != null) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.height(iconBoxHeight),
                            ) {
                                Icon(
                                    painter = painterResource(pod.iconRes),
                                    contentDescription = null,
                                    tint = iconColor,
                                    modifier = Modifier.size(iconSize),
                                )
                            }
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
                        modifier = if (valOffsetX != 0.dp || valOffsetY != 0.dp) {
                            Modifier.offset(x = valOffsetX, y = valOffsetY)
                        } else {
                            Modifier
                        },
                    )
                }
            }
        }
    }
}

/**
 * Computes exact C1-smooth vertex loop in normalized `450 × 450` space for the full-width
 * curved system-message pod (`R_outer = 186.0`, `y = 148..302`, `f = 18.0`).
 * Horizontally and vertically symmetric, clearing `9h`/`3h` reticle ticks at `r = 195.4`.
 */
internal fun buildSystemStatusPodVertices(): List<Pair<Double, Double>> =
    buildFullWidthBezelPodVertices(yTop = 148.0, yBot = 302.0, fillet = 18.0)

fun buildSystemStatusPodPath(canvasSize: Size): Path =
    verticesToScaledPath(cachedSystemStatusVertices, canvasSize)

/**
 * Curved bezel-conforming system-message pod (PHONE OFFLINE, BRIDGE STOPPED,
 * BRIDGE ACTIVE, AUTH REQUIRED, UPLINK STANDBY, LOADING UNIVERSE).
 */
@Composable
fun SuitLinkSystemStatusPod(
    headline: String,
    detail: String,
    accentColor: Color,
    isAmbient: Boolean,
    modifier: Modifier = Modifier,
) {
    val palette = LocalSuitLinkPalette.current
    val fill = if (isAmbient) Color.Black else palette.podFill
    val border = if (isAmbient) palette.ambientBorder else accentColor
    val headlineColor = if (isAmbient) palette.textMuted.copy(alpha = 0.55f) else accentColor
    val detailColor = if (isAmbient) palette.textSecondary.copy(alpha = 0.40f) else palette.textSecondary

    HudNormalizedBox(modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawWithCache {
                    val podPath = buildSystemStatusPodPath(size)
                    val podStroke = Stroke(width = 1.25.dp.toPx(), join = StrokeJoin.Round)
                    onDrawBehind {
                        drawPath(path = podPath, color = fill)
                        drawPath(path = podPath, color = border, style = podStroke)
                    }
                },
        )

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically),
            modifier = Modifier.hudSlot(
                offsetYFrac = -3.0f / 450f,
                widthFrac = 300f / 450f,
                heightFrac = 120f / 450f,
            ),
        ) {
            Text(
                text = headline,
                style = TextStyle(
                    fontFamily = ChakraPetchFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.5.sp,
                    lineHeight = 15.5.sp,
                    letterSpacing = 0.45.sp,
                ),
                color = headlineColor,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = detail,
                style = TextStyle(
                    fontFamily = ChakraPetchFontFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 9.5.sp,
                    lineHeight = 12.sp,
                    letterSpacing = 0.2.sp,
                ),
                color = detailColor,
                textAlign = TextAlign.Center,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun RadialBracketTick(color: Color) {
    Box(
        modifier = Modifier
            .size(width = 1.2.dp, height = 5.5.dp)
            .background(color = color, shape = RoundedCornerShape(1.dp)),
    )
}

/**
 * Curved 12 o'clock section header with dynamic framing brackets flanking the text.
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
    val bracketColor = if (isAmbient) palette.reticleTick.copy(alpha = 0.24f) else palette.reticleTick

    CurvedLayout(
        anchor = 270f,
        angularDirection = CurvedDirection.Angular.Clockwise,
        modifier = modifier.fillMaxSize(),
    ) {
        curvedComposable(
            radialAlignment = CurvedAlignment.Radial.Center,
            modifier = CurvedModifier.padding(radial = 8.dp),
        ) {
            RadialBracketTick(color = bracketColor)
        }
        curvedText(
            text = title,
            color = color,
            fontFamily = ChakraPetchFontFamily,
            fontWeight = FontWeight.Bold,
            style = SuitLinkHudText.curvedHeader,
            modifier = CurvedModifier.padding(radial = 8.dp, angular = 4.dp),
            maxSweepAngle = 68f,
            overflow = TextOverflow.Ellipsis,
        )
        curvedComposable(
            radialAlignment = CurvedAlignment.Radial.Center,
            modifier = CurvedModifier.padding(radial = 8.dp),
        ) {
            RadialBracketTick(color = bracketColor)
        }
    }
}

/**
 * Curved 6 o'clock pilot status footer matching Stitch (`<bracket> <person> <USERNAME> // <STATUS> <bracket>`).
 * Brackets move dynamically with text width at any handle length, sitting at `radial = 16.dp` above the pager dots.
 */
@Composable
fun SuitLinkPilotFooter(
    pilotHandle: String,
    statusText: String,
    isAmbient: Boolean,
    modifier: Modifier = Modifier,
) {
    val palette = LocalSuitLinkPalette.current
    val textColor = if (isAmbient) palette.textMuted.copy(alpha = 0.30f) else palette.textMuted
    val iconColor = if (isAmbient) palette.textMuted.copy(alpha = 0.30f) else palette.accent
    val bracketColor = if (isAmbient) palette.reticleTick.copy(alpha = 0.24f) else palette.reticleTick

    CurvedLayout(
        anchor = 90f,
        angularDirection = CurvedDirection.Angular.CounterClockwise,
        modifier = modifier.fillMaxSize(),
    ) {
        curvedComposable(
            radialAlignment = CurvedAlignment.Radial.Center,
            modifier = CurvedModifier.padding(radial = 16.dp),
        ) {
            RadialBracketTick(color = bracketColor)
        }
        curvedComposable(
            radialAlignment = CurvedAlignment.Radial.Center,
            modifier = CurvedModifier.padding(radial = 16.dp, angular = 3.dp),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_complication_player),
                contentDescription = null,
                tint = iconColor,
                modifier = Modifier.size(9.dp),
            )
        }
        curvedText(
            text = "$pilotHandle // $statusText",
            color = textColor,
            fontFamily = ChakraPetchFontFamily,
            fontWeight = FontWeight.Bold,
            style = SuitLinkHudText.arcGaugeLabel,
            modifier = CurvedModifier.padding(radial = 16.dp, angular = 2.dp),
            maxSweepAngle = 86f,
            overflow = TextOverflow.Ellipsis,
        )
        curvedComposable(
            radialAlignment = CurvedAlignment.Radial.Center,
            modifier = CurvedModifier.padding(radial = 16.dp),
        ) {
            RadialBracketTick(color = bracketColor)
        }
    }
}
