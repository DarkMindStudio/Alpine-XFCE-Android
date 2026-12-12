package org.nanomuse.alpine.ui.desktop

import android.annotation.SuppressLint
import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import org.nanomuse.alpine.core.MouseMode
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Transparent input layer that implements the two touch based pointer modes.
 *
 *  - TOUCHPAD: relative pointer movement, tap = left click, long press = right
 *    click, two finger vertical drag = scroll.
 *  - DIRECT: absolute pointer at the touched position, down/up = left click.
 *
 * In PHYSICAL mode this view is hidden and untouched events reach the WebView,
 * which is where noVNC handles a real USB/Bluetooth mouse.
 */
class TouchpadView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    interface Listener {
        fun onMoveRel(dx: Float, dy: Float)
        fun onDownClient(x: Float, y: Float)
        fun onMoveClient(x: Float, y: Float)
        fun onUpClient(x: Float, y: Float)
        fun onTap()
        fun onRightClick()
        fun onScroll(steps: Int)
    }

    var listener: Listener? = null

    var mode: MouseMode = MouseMode.TOUCHPAD
        set(value) {
            field = value
            visibility = if (value == MouseMode.PHYSICAL) GONE else VISIBLE
        }

    var sensitivity: Int = 100

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val scrollStep = 24f * resources.displayMetrics.density

    private var lastX = 0f
    private var lastY = 0f
    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L
    private var moved = false
    private var multiTouch = false
    private var scrollAnchor = 0f
    private var scrollAccumulator = 0f
    private var longPressFired = false

    private val longPress = Runnable {
        if (!moved && !multiTouch && isAttachedToWindow) {
            longPressFired = true
            listener?.onRightClick()
        }
    }

    init {
        isClickable = true
        isFocusable = false
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val target = listener ?: return false
        if (mode == MouseMode.PHYSICAL) return false

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                removeCallbacks(longPress)
                lastX = event.x
                lastY = event.y
                downX = event.x
                downY = event.y
                downTime = System.currentTimeMillis()
                moved = false
                multiTouch = false
                longPressFired = false
                scrollAccumulator = 0f
                if (mode == MouseMode.DIRECT) target.onDownClient(event.x, event.y)
                postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                if (event.pointerCount >= 2) {
                    removeCallbacks(longPress)
                    if (mode == MouseMode.DIRECT) target.onUpClient(lastX, lastY)
                    multiTouch = true
                    moved = true
                    scrollAnchor = averageY(event)
                    scrollAccumulator = 0f
                }
            }

            MotionEvent.ACTION_MOVE -> {
                if (multiTouch || event.pointerCount >= 2) {
                    if (!multiTouch) {
                        multiTouch = true
                        scrollAnchor = averageY(event)
                        scrollAccumulator = 0f
                    }
                    val y = averageY(event)
                    scrollAccumulator += y - scrollAnchor
                    scrollAnchor = y
                    while (abs(scrollAccumulator) >= scrollStep) {
                        val direction = if (scrollAccumulator > 0) 1 else -1
                        target.onScroll(direction)
                        scrollAccumulator -= direction * scrollStep
                    }
                    return true
                }

                val dx = event.x - lastX
                val dy = event.y - lastY
                if (!moved && hypot(event.x - downX, event.y - downY) > touchSlop) {
                    moved = true
                    removeCallbacks(longPress)
                }
                if (mode == MouseMode.DIRECT) {
                    if (moved) target.onMoveClient(event.x, event.y)
                } else {
                    val scale = (sensitivity.coerceIn(20, 200) / 100f) * 1.5f
                    if (width > 0 && height > 0) {
                        target.onMoveRel(dx * scale / width, dy * scale / height)
                    }
                }
                lastX = event.x
                lastY = event.y
            }

            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPress)
                if (mode == MouseMode.DIRECT && !multiTouch) {
                    target.onUpClient(event.x, event.y)
                } else if (!moved && !multiTouch && !longPressFired &&
                    System.currentTimeMillis() - downTime < 320
                ) {
                    target.onTap()
                }
                multiTouch = false
                moved = false
            }

            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPress)
                if (mode == MouseMode.DIRECT) target.onUpClient(lastX, lastY)
                multiTouch = false
                moved = false
            }
        }
        return true
    }

    private fun averageY(event: MotionEvent): Float {
        val count = minOf(event.pointerCount, 2)
        if (count <= 0) return event.y
        var sum = 0f
        for (index in 0 until count) sum += event.getY(index)
        return sum / count
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(longPress)
        super.onDetachedFromWindow()
    }
}
