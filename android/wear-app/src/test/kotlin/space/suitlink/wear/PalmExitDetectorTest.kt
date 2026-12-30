package space.suitlink.wear

import android.view.KeyEvent
import android.view.MotionEvent
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PalmExitDetectorTest {

    @Test
    fun actionCancelFollowedByAmbientEnterWithinWindowFinishesOnce() {
        val detector = PalmExitDetector(palmWindowMs = 1_500L)
        detector.onWindowTouchAction(MotionEvent.ACTION_CANCEL, nowElapsedMs = 10_000L)

        assertTrue(detector.shouldFinishOnAmbientEnter(nowElapsedMs = 10_400L))
        // Latch is consumed after firing once
        assertFalse(detector.shouldFinishOnAmbientEnter(nowElapsedMs = 10_500L))
    }

    @Test
    fun inactivityAmbientEnterWithoutCancelOrOutsideWindowDoesNotFinish() {
        val detector = PalmExitDetector(palmWindowMs = 1_500L)
        assertFalse(detector.shouldFinishOnAmbientEnter(nowElapsedMs = 5_000L))

        detector.onWindowTouchAction(MotionEvent.ACTION_CANCEL, nowElapsedMs = 10_000L)
        assertFalse(detector.shouldFinishOnAmbientEnter(nowElapsedMs = 11_501L))
    }

    @Test
    fun pauseExitsOnlyWhenScreenTurnsNonInteractiveAfterCancel() {
        val detector = PalmExitDetector(palmWindowMs = 1_500L)

        // Quick Settings shade / overlay (screen stays interactive) must not exit
        detector.onWindowTouchAction(MotionEvent.ACTION_CANCEL, nowElapsedMs = 20_000L)
        assertFalse(detector.shouldFinishOnPause(isInteractive = true, nowElapsedMs = 20_200L))

        // AOD-off palm cover (screen turns non-interactive) must exit
        detector.onWindowTouchAction(MotionEvent.ACTION_CANCEL, nowElapsedMs = 30_000L)
        assertTrue(detector.shouldFinishOnPause(isInteractive = false, nowElapsedMs = 30_300L))
    }

    @Test
    fun isSleepKeyMatchesOnlyKeycodeSleep() {
        val detector = PalmExitDetector()
        assertTrue(detector.isSleepKey(KeyEvent.KEYCODE_SLEEP))
        assertFalse(detector.isSleepKey(KeyEvent.KEYCODE_BACK))
        assertFalse(detector.isSleepKey(KeyEvent.KEYCODE_HOME))
    }

    @Test
    fun resetClearsPendingSystemCancel() {
        val detector = PalmExitDetector(palmWindowMs = 1_500L)
        detector.onWindowTouchAction(MotionEvent.ACTION_CANCEL, nowElapsedMs = 50_000L)
        detector.reset()
        assertFalse(detector.shouldFinishOnAmbientEnter(nowElapsedMs = 50_100L))
    }
}
