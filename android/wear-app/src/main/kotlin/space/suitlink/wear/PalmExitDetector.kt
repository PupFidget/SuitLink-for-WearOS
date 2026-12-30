package space.suitlink.wear

import android.view.KeyEvent
import android.view.MotionEvent

/**
 * Distinguishes a palm-cover-to-sleep gesture from normal inactivity timeouts and overlays.
 *
 * When a user covers the watch screen with their palm, Wear OS interrupts active touch input
 * with [MotionEvent.ACTION_CANCEL] shortly before entering ambient mode or turning off the screen
 * (or dispatches [KeyEvent.KEYCODE_SLEEP]). Normal inactivity timeouts enter ambient mode without
 * a preceding touch cancellation, and pulling down Quick Settings leaves the device interactive.
 */
class PalmExitDetector(
    private val palmWindowMs: Long = DEFAULT_PALM_WINDOW_MS,
) {
    private var lastSystemCancelElapsedMs: Long = Long.MIN_VALUE

    fun onWindowTouchAction(actionMasked: Int, nowElapsedMs: Long) {
        if (actionMasked == MotionEvent.ACTION_CANCEL) {
            lastSystemCancelElapsedMs = nowElapsedMs
        }
    }

    fun isSleepKey(keyCode: Int): Boolean =
        keyCode == KeyEvent.KEYCODE_SLEEP

    fun shouldFinishOnAmbientEnter(nowElapsedMs: Long): Boolean =
        consumeRecentCancel(nowElapsedMs)

    fun shouldFinishOnPause(isInteractive: Boolean, nowElapsedMs: Long): Boolean =
        !isInteractive && consumeRecentCancel(nowElapsedMs)

    fun reset() {
        lastSystemCancelElapsedMs = Long.MIN_VALUE
    }

    private fun consumeRecentCancel(nowElapsedMs: Long): Boolean {
        val last = lastSystemCancelElapsedMs
        if (last == Long.MIN_VALUE) return false
        val isRecent = (nowElapsedMs - last) in 0L..palmWindowMs
        lastSystemCancelElapsedMs = Long.MIN_VALUE
        return isRecent
    }

    companion object {
        const val DEFAULT_PALM_WINDOW_MS = 1_500L
    }
}
