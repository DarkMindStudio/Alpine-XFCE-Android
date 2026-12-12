package org.nanomuse.alpine.ui.desktop

import android.annotation.SuppressLint
import android.content.Context
import android.util.AttributeSet
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import androidx.annotation.ColorRes
import androidx.core.content.ContextCompat
import org.nanomuse.alpine.R
import org.nanomuse.alpine.core.MouseMode

/**
 * Movable, collapsible control bar shown on top of the Linux desktop.
 * Every button is a real control; nothing here is decorative.
 */
class FloatingControlBar @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : FrameLayout(context, attrs) {

    interface Listener {
        fun onModeRequested(anchor: View)
        fun onLeftClick()
        fun onRightClick()
        fun onScroll(steps: Int)
        fun onKeyboardToggle()
        fun onFullscreenToggle()
        fun onStopRequested()
    }

    var listener: Listener? = null

    var mode: MouseMode = MouseMode.TOUCHPAD
        private set

    private val root: LinearLayout =
        LayoutInflater.from(context).inflate(R.layout.view_control_bar, this, false) as LinearLayout

    private val content: LinearLayout = root.findViewById(R.id.barContent)
    private val expand: ImageButton = root.findViewById(R.id.btnExpand)
    private val statusDot: View = root.findViewById(R.id.statusDot)
    private val dragHandle: View = root.findViewById(R.id.dragHandle)

    private var collapsed = false
    private var dragging = false
    private var downRawX = 0f
    private var downRawY = 0f
    private var startTranslationX = 0f
    private var startTranslationY = 0f

    init {
        addView(root)
        // This view fills the screen so the bar can be dragged anywhere. It must
        // NOT be clickable, otherwise it swallows every touch before the
        // touchpad/direct-touch layer underneath ever sees it.
        isClickable = false
        val params = root.layoutParams as LayoutParams
        params.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        params.bottomMargin = (24 * resources.displayMetrics.density).toInt()
        root.layoutParams = params

        root.findViewById<View>(R.id.btnMode).setOnClickListener { listener?.onModeRequested(it) }
        root.findViewById<View>(R.id.btnLeftClick).setOnClickListener { listener?.onLeftClick() }
        root.findViewById<View>(R.id.btnRightClick).setOnClickListener { listener?.onRightClick() }
        root.findViewById<View>(R.id.btnScrollUp).setOnClickListener { listener?.onScroll(-1) }
        root.findViewById<View>(R.id.btnScrollDown).setOnClickListener { listener?.onScroll(1) }
        root.findViewById<View>(R.id.btnKeyboard).setOnClickListener { listener?.onKeyboardToggle() }
        root.findViewById<View>(R.id.btnFullscreen).setOnClickListener { listener?.onFullscreenToggle() }
        root.findViewById<View>(R.id.btnStop).setOnClickListener { listener?.onStopRequested() }
        root.findViewById<View>(R.id.btnCollapse).setOnClickListener { setCollapsed(true) }
        expand.setOnClickListener { setCollapsed(false) }

        installDrag(dragHandle)
    }

    fun setMode(value: MouseMode) {
        mode = value
    }

    fun setConnectionColor(@ColorRes color: Int) {
        statusDot.backgroundTintList = ContextCompat.getColorStateList(context, color)
    }

    /** Console sessions have no pointer or VNC keyboard: hide those controls. */
    fun setConsoleMode() {
        listOf(
            R.id.btnMode,
            R.id.btnLeftClick,
            R.id.btnRightClick,
            R.id.btnScrollUp,
            R.id.btnScrollDown,
            R.id.btnKeyboard
        ).forEach { id -> root.findViewById<View>(id).visibility = View.GONE }
    }

    fun isCollapsed(): Boolean = collapsed

    fun setCollapsed(value: Boolean) {
        collapsed = value
        content.visibility = if (value) GONE else VISIBLE
        expand.visibility = if (value) VISIBLE else GONE
        // A layout change of the bar invalidates the drag clamp; keep it on screen.
        post { clampTranslation() }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun installDrag(handle: View) {
        handle.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dragging = true
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startTranslationX = root.translationX
                    startTranslationY = root.translationY
                }

                MotionEvent.ACTION_MOVE -> {
                    if (!dragging) return@setOnTouchListener true
                    root.translationX = startTranslationX + (event.rawX - downRawX)
                    root.translationY = startTranslationY + (event.rawY - downRawY)
                    clampTranslation()
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> dragging = false
            }
            true
        }
    }

    private fun clampTranslation() {
        val parentWidth = width
        val parentHeight = height
        if (parentWidth <= 0 || parentHeight <= 0) return
        val barWidth = root.width
        val barHeight = root.height
        val baseLeft = ((parentWidth - barWidth) / 2f)
        val baseTop = parentHeight - barHeight - root.layoutParams.let {
            ((it as? LayoutParams)?.bottomMargin ?: 0).toFloat()
        }
        val minTranslationX = -baseLeft
        val maxTranslationX = parentWidth - barWidth - baseLeft
        val minTranslationY = -baseTop
        val maxTranslationY = parentHeight - barHeight - baseTop
        root.translationX = root.translationX.coerceIn(minTranslationX, maxTranslationX)
        root.translationY = root.translationY.coerceIn(minTranslationY, maxTranslationY)
    }
}
