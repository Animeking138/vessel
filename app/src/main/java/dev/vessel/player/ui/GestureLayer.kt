package dev.vessel.player.ui

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import dev.vessel.player.theme.Gesture
import dev.vessel.player.theme.GestureResolver
import dev.vessel.player.theme.Zone
import kotlin.math.abs

/**
 * Transparent full-screen touch layer: translates touch zones + gestures into
 * theme-mapped actions. Sits under the control bar, so buttons win where they overlap.
 */
class GestureLayer @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    var gestures: Map<String, String> = emptyMap()
    var durationMs: Long = 0

    var onSeekRelative: (Double) -> Unit = {}
    var onVolumeDelta: (Float) -> Unit = {}
    var onBrightnessDelta: (Float) -> Unit = {}
    var onAction: (String) -> Unit = {}
    var onToggleControls: () -> Unit = {}

    private val handler = Handler(Looper.getMainLooper())
    private val slop = 20f * resources.displayMetrics.density

    private var zone = Zone.CENTER
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var downAt = 0L
    private var moved = false
    private var dragging = false
    private var waitingSecondTap = false
    private var pendingTap: Runnable? = null

    private fun resolve(gesture: Gesture) = GestureResolver.resolve(gestures, zone, gesture)

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                lastX = event.x
                lastY = event.y
                downAt = System.currentTimeMillis()
                moved = false
                dragging = false
                zone = when {
                    event.x < width / 3f -> Zone.LEFT
                    event.x > width * 2 / 3f -> Zone.RIGHT
                    else -> Zone.CENTER
                }
            }

            MotionEvent.ACTION_MOVE -> {
                if (!moved && (abs(event.x - downX) > slop || abs(event.y - downY) > slop)) {
                    moved = true
                    dragging = true
                    cancelPendingTap()
                    lastX = event.x
                    lastY = event.y
                }
                if (dragging) {
                    val dx = event.x - lastX
                    val dy = event.y - lastY
                    if (abs(dx) > abs(dy)) {
                        if (resolve(Gesture.DRAG_H) == "seek") {
                            onSeekRelative(dx / width.toDouble())
                        }
                    } else {
                        when (resolve(Gesture.DRAG_V)) {
                            "volume" -> onVolumeDelta(dy / height)
                            "brightness" -> onBrightnessDelta(dy / height)
                        }
                    }
                    lastX = event.x
                    lastY = event.y
                }
            }

            MotionEvent.ACTION_UP -> {
                if (!moved) {
                    if (System.currentTimeMillis() - downAt >= 500) {
                        fire(Gesture.LONG_PRESS)
                    } else if (waitingSecondTap) {
                        cancelPendingTap()
                        fire(Gesture.DOUBLE_TAP)
                    } else {
                        waitingSecondTap = true
                        pendingTap = Runnable {
                            waitingSecondTap = false
                            onToggleControls()
                        }.also { handler.postDelayed(it, 260) }
                    }
                }
                dragging = false
            }

            MotionEvent.ACTION_CANCEL -> {
                cancelPendingTap()
                dragging = false
            }
        }
        return true
    }

    private fun fire(gesture: Gesture) {
        val action = resolve(gesture)
        if (action != GestureResolver.NONE) onAction(action)
    }

    private fun cancelPendingTap() {
        pendingTap?.let { handler.removeCallbacks(it) }
        pendingTap = null
        waitingSecondTap = false
    }
}
