package space.suitlink.wear

import space.suitlink.wear.ui.EkgWaveform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EkgWaveformTest {

    @Test
    fun shouldAnimateOnlyWhenInteractiveActiveAndPositiveBpm() {
        assertTrue(EkgWaveform.shouldAnimate(bpm = 60, isAmbient = false, isPageActive = true))
        assertTrue(EkgWaveform.shouldAnimate(bpm = 140, isAmbient = false, isPageActive = true))

        assertFalse(EkgWaveform.shouldAnimate(bpm = 60, isAmbient = true, isPageActive = true))
        assertFalse(EkgWaveform.shouldAnimate(bpm = 60, isAmbient = false, isPageActive = false))
        assertFalse(EkgWaveform.shouldAnimate(bpm = null, isAmbient = false, isPageActive = true))
        assertFalse(EkgWaveform.shouldAnimate(bpm = 0, isAmbient = false, isPageActive = true))
        assertFalse(EkgWaveform.shouldAnimate(bpm = -10, isAmbient = false, isPageActive = true))
    }

    @Test
    fun beatPeriodAndAdvancePhaseScaleProportionallyWithBpmAndClampBounds() {
        assertEquals(1_000f, EkgWaveform.beatPeriodMs(60), 0.01f)
        assertEquals(500f, EkgWaveform.beatPeriodMs(120), 0.01f)
        assertEquals(2_000f, EkgWaveform.beatPeriodMs(10), 0.01f) // clamped to 30 BPM
        assertEquals(60_000f / 220f, EkgWaveform.beatPeriodMs(300), 0.01f) // clamped to 220 BPM

        // 100 ms at 60 BPM = 0.10 cycles; at 120 BPM = 0.20 cycles
        val dt100Ms = 100_000_000L
        assertEquals(0.10f, EkgWaveform.advancePhase(0f, dt100Ms, bpm = 60), 1e-4f)
        assertEquals(0.20f, EkgWaveform.advancePhase(0f, dt100Ms, bpm = 120), 1e-4f)

        // Frame delta larger than 100 ms is clamped to MAX_FRAME_DELTA_NANOS
        assertEquals(0.10f, EkgWaveform.advancePhase(0f, 5_000_000_000L, bpm = 60), 1e-4f)
        assertEquals(0.50f, EkgWaveform.advancePhase(0.50f, -50_000_000L, bpm = 60), 1e-4f)

        // Wraps cleanly into [0, 1)
        val wrapped = EkgWaveform.advancePhase(0.95f, dt100Ms, bpm = 60)
        assertEquals(0.05f, wrapped, 1e-4f)
        assertTrue(wrapped in 0f..<1f)
    }

    @Test
    fun samplePointHitsAllVerticesAndStaysNormalized() {
        EkgWaveform.vertices.forEach { (vx, vy) ->
            val (sx, sy) = EkgWaveform.samplePoint(vx)
            assertEquals(vx, sx, 1e-4f)
            assertEquals(vy, sy, 1e-4f)
        }

        for (i in 0..100) {
            val p = i / 100f
            val (sx, sy) = EkgWaveform.samplePoint(p)
            assertTrue("x=$sx out of [0,1] at phase=$p", sx in 0f..1f)
            assertTrue("y=$sy out of [0,1] at phase=$p", sy in 0f..1f)
        }

        assertEquals(EkgWaveform.vertices.size - 1, 6)
        assertEquals(28, EkgWaveform.microSegments.size)
    }

    @Test
    fun phosphorTrailAlphaPeaksDecaysAndWrapsAcrossCycleBoundary() {
        // Peak at head
        assertEquals(1.0f, EkgWaveform.phosphorTrailAlpha(segmentU = 0.50f, headPhase = 0.50f), 1e-4f)
        // Halfway down 0.55 tail
        assertEquals(0.5f, EkgWaveform.phosphorTrailAlpha(segmentU = 0.225f, headPhase = 0.50f), 1e-4f)
        // Outside tail (just ahead of sweep head or further than 0.55 behind)
        assertEquals(0.0f, EkgWaveform.phosphorTrailAlpha(segmentU = 0.55f, headPhase = 0.50f), 1e-4f)
        assertEquals(0.0f, EkgWaveform.phosphorTrailAlpha(segmentU = 0.90f, headPhase = 0.50f), 1e-4f)
        // Wrap around 1.0 -> 0.0 (segment at 0.90 is 0.15 behind head at 0.05)
        val expectedWrapped = 1f - 0.15f / 0.55f
        assertEquals(expectedWrapped, EkgWaveform.phosphorTrailAlpha(segmentU = 0.90f, headPhase = 0.05f), 1e-4f)
    }
}
