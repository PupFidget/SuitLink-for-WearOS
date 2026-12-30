package space.suitlink.wear.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp

/**
 * Pure P-QRS-T waveform math for SuitLink EKG indicators, aligned to
 * `ic_complication_heart.xml` and `watchface.xml`.
 */
object EkgWaveform {
    const val MIN_ANIMATED_BPM = 30
    const val MAX_ANIMATED_BPM = 220
    const val MAX_FRAME_DELTA_NANOS = 100_000_000L

    data class EkgMicroSegment(
        val x0: Float,
        val y0: Float,
        val x1: Float,
        val y1: Float,
        val uMid: Float,
    )

    val vertices: List<Pair<Float, Float>> = listOf(
        0.00f to 0.52f,
        0.23f to 0.52f,
        0.34f to 0.25f,
        0.50f to 0.82f,
        0.66f to 0.17f,
        0.77f to 0.52f,
        1.00f to 0.52f,
    )

    // 28 precomputed micro-segments across the 6 polyline spans (zero draw-phase allocations).
    val microSegments: List<EkgMicroSegment> = buildList(28) {
        val stepsPerSpan = intArrayOf(5, 4, 5, 5, 4, 5)
        for (i in 0 until vertices.lastIndex) {
            val (ax, ay) = vertices[i]
            val (bx, by) = vertices[i + 1]
            val steps = stepsPerSpan[i]
            for (s in 0 until steps) {
                val t0 = s.toFloat() / steps
                val t1 = (s + 1).toFloat() / steps
                val x0 = ax + (bx - ax) * t0
                val y0 = ay + (by - ay) * t0
                val x1 = ax + (bx - ax) * t1
                val y1 = ay + (by - ay) * t1
                add(EkgMicroSegment(x0, y0, x1, y1, (x0 + x1) * 0.5f))
            }
        }
    }

    fun beatPeriodMs(bpm: Int): Float =
        60_000f / bpm.coerceIn(MIN_ANIMATED_BPM, MAX_ANIMATED_BPM).toFloat()

    fun shouldAnimate(bpm: Int?, isAmbient: Boolean, isPageActive: Boolean): Boolean =
        !isAmbient && isPageActive && bpm != null && bpm > 0

    fun advancePhase(currentPhase: Float, deltaNanos: Long, bpm: Int): Float {
        val clampedDelta = deltaNanos.coerceIn(0L, MAX_FRAME_DELTA_NANOS)
        val clampedBpm = bpm.coerceIn(MIN_ANIMATED_BPM, MAX_ANIMATED_BPM)
        val deltaCycles = (clampedDelta / 1_000_000_000f) * (clampedBpm / 60f)
        val next = (currentPhase + deltaCycles) % 1f
        return if (next < 0f) next + 1f else next
    }

    fun samplePoint(phase: Float): Pair<Float, Float> {
        val p = phase.coerceIn(0f, 1f)
        for (i in 0 until vertices.lastIndex) {
            val (ax, ay) = vertices[i]
            val (bx, by) = vertices[i + 1]
            if (p <= bx) {
                val span = (bx - ax).coerceAtLeast(1e-6f)
                val t = ((p - ax) / span).coerceIn(0f, 1f)
                return p to (ay + (by - ay) * t)
            }
        }
        return vertices.last()
    }

    fun phosphorTrailAlpha(segmentU: Float, headPhase: Float, tailLength: Float = 0.55f): Float {
        if (tailLength <= 0f) return 0f
        val d = ((headPhase - segmentU) % 1f + 1f) % 1f
        return if (d < tailLength) 1f - d / tailLength else 0f
    }
}

/**
 * BPM-synced phosphor-sweep EKG trace icon.
 *
 * Frame-rate phase updates are read strictly inside `drawBehind` so there are zero
 * per-frame recompositions, and `withFrameNanos` stops completely when ambient,
 * off-page, or offline/zero BPM.
 */
@Composable
fun AnimatedEkgTraceIcon(
    bpm: Int?,
    color: Color,
    glowColor: Color,
    isAmbient: Boolean,
    isPageActive: Boolean,
    modifier: Modifier = Modifier,
) {
    val animate = EkgWaveform.shouldAnimate(bpm, isAmbient, isPageActive)
    val currentBpm by rememberUpdatedState(bpm)
    val phaseState = remember { mutableFloatStateOf(0f) }

    LaunchedEffect(animate) {
        if (!animate) return@LaunchedEffect
        var lastNanos = -1L
        while (true) {
            withFrameNanos { frameNanos ->
                if (lastNanos >= 0L) {
                    val activeBpm = currentBpm
                    if (activeBpm != null && activeBpm > 0) {
                        phaseState.floatValue = EkgWaveform.advancePhase(
                            currentPhase = phaseState.floatValue,
                            deltaNanos = frameNanos - lastNanos,
                            bpm = activeBpm,
                        )
                    }
                }
                lastNanos = frameNanos
            }
        }
    }

    Box(
        modifier = modifier.drawBehind {
            val padX = 1.2.dp.toPx()
            val padY = 1.dp.toPx()
            val drawW = (size.width - padX * 2f).coerceAtLeast(1f)
            val drawH = (size.height - padY * 2f).coerceAtLeast(1f)
            val strokePx = 1.45.dp.toPx()

            fun pt(nx: Float, ny: Float): Offset =
                Offset(padX + nx * drawW, padY + ny * drawH)

            val verts = EkgWaveform.vertices
            if (!animate) {
                for (i in 0 until verts.lastIndex) {
                    drawLine(
                        color = color,
                        start = pt(verts[i].first, verts[i].second),
                        end = pt(verts[i + 1].first, verts[i + 1].second),
                        strokeWidth = strokePx,
                        cap = StrokeCap.Round,
                    )
                }
                return@drawBehind
            }

            val phase = phaseState.floatValue
            val baseColor = color.copy(alpha = color.alpha * 0.26f)
            for (i in 0 until verts.lastIndex) {
                drawLine(
                    color = baseColor,
                    start = pt(verts[i].first, verts[i].second),
                    end = pt(verts[i + 1].first, verts[i + 1].second),
                    strokeWidth = strokePx,
                    cap = StrokeCap.Round,
                )
            }

            val segments = EkgWaveform.microSegments
            for (i in segments.indices) {
                val seg = segments[i]
                val trail = EkgWaveform.phosphorTrailAlpha(seg.uMid, phase)
                if (trail <= 0.01f) continue
                val segAlpha = 0.26f + 0.74f * trail
                drawLine(
                    color = color.copy(alpha = color.alpha * segAlpha),
                    start = pt(seg.x0, seg.y0),
                    end = pt(seg.x1, seg.y1),
                    strokeWidth = strokePx,
                    cap = StrokeCap.Round,
                )
            }

            val (headX, headY) = EkgWaveform.samplePoint(phase)
            val headOffset = pt(headX, headY)
            drawCircle(
                color = glowColor.copy(alpha = glowColor.alpha * 0.35f),
                radius = 2.4.dp.toPx(),
                center = headOffset,
            )
            drawCircle(
                color = color,
                radius = 1.25.dp.toPx(),
                center = headOffset,
            )
        },
    )
}
