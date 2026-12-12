package org.nanomuse.alpine.ui.desktop

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import org.nanomuse.alpine.R

/**
 * Persian friendly on-screen keyboard for the remote desktop.
 *
 * Text is never buffered locally: every committed character is forwarded to
 * the remote session, and Backspace/Enter are translated into real X11 keys.
 * Sticky Ctrl/Alt/Shift are always released when the panel closes so a
 * modifier can never get stuck in the remote session.
 */
class KeyboardPanel @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : FrameLayout(context, attrs) {

    interface Listener {
        fun onTextCommitted(text: String)
        fun onBackspace(count: Int)
        fun onSpecialKey(keysym: Int)
        fun onModifierChanged(keysym: Int, active: Boolean)
    }

    var listener: Listener? = null

    private val root: View =
        LayoutInflater.from(context).inflate(R.layout.view_keyboard, this, false)

    private val remoteInput: RemoteEditText
    private val hint: TextView
    private val handler = Handler(Looper.getMainLooper())
    private val modifiers = LinkedHashMap<Int, MaterialButton>()

    init {
        addView(root)
        remoteInput = root.findViewById(R.id.remoteInput)
        hint = root.findViewById(R.id.tvKeyboardHint)

        remoteInput.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        remoteInput.onText = { text -> listener?.onTextCommitted(text) }
        remoteInput.onBackspace = { count -> listener?.onBackspace(count) }
        remoteInput.onEnter = { listener?.onSpecialKey(KEY_RETURN) }

        root.findViewById<View>(R.id.btnKeyboardClose).setOnClickListener { hide() }

        bindKey(R.id.keyTab, KEY_TAB)
        bindKey(R.id.keyEsc, KEY_ESCAPE)
        bindKey(R.id.keyEnter, KEY_RETURN)
        bindKey(R.id.keyBackspace, KEY_BACKSPACE)
        bindKey(R.id.keyDelete, KEY_DELETE)
        bindKey(R.id.keyLeft, KEY_LEFT)
        bindKey(R.id.keyRight, KEY_RIGHT)
        bindKey(R.id.keyUp, KEY_UP)
        bindKey(R.id.keyDown, KEY_DOWN)
        bindKey(R.id.keyHome, KEY_HOME)
        bindKey(R.id.keyEnd, KEY_END)
        bindKey(R.id.keyF1, KEY_F1)
        bindKey(R.id.keyF2, KEY_F2)
        bindKey(R.id.keyF3, KEY_F3)
        bindKey(R.id.keyF4, KEY_F4)
        bindKey(R.id.keyF5, KEY_F5)
        bindKey(R.id.keyF6, KEY_F6)
        bindKey(R.id.keyF7, KEY_F7)
        bindKey(R.id.keyF8, KEY_F8)
        bindKey(R.id.keyF9, KEY_F9)
        bindKey(R.id.keyF10, KEY_F10)
        bindKey(R.id.keyF11, KEY_F11)
        bindKey(R.id.keyF12, KEY_F12)

        bindModifier(R.id.keyCtrl, KEY_CONTROL_L)
        bindModifier(R.id.keyAlt, KEY_ALT_L)
        bindModifier(R.id.keyShift, KEY_SHIFT_L)
    }

    fun isPanelVisible(): Boolean = root.visibility == VISIBLE

    fun hasRemoteFocus(): Boolean = remoteInput.hasFocus()

    fun show() {
        root.visibility = VISIBLE
        handler.postDelayed({
            if (!isPanelVisible()) return@postDelayed
            remoteInput.requestFocus()
            val input = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            input.showSoftInput(remoteInput, InputMethodManager.SHOW_IMPLICIT)
        }, 120)
    }

    fun hide() {
        releaseModifiers()
        val input = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        input.hideSoftInputFromWindow(remoteInput.windowToken, 0)
        remoteInput.clearFocus()
        root.visibility = GONE
    }

    fun releaseModifiers() {
        modifiers.forEach { (keysym, button) ->
            if (button.isActivated) {
                button.isActivated = false
                button.setTextColor(DEFAULT_KEY_COLOR)
                listener?.onModifierChanged(keysym, false)
            }
        }
    }

    /** Simulates a click on a special key from hardware input. */
    fun sendSpecialKey(keysym: Int) {
        listener?.onSpecialKey(keysym)
    }

    private fun bindKey(id: Int, keysym: Int) {
        root.findViewById<View>(id).setOnClickListener { listener?.onSpecialKey(keysym) }
    }

    private fun bindModifier(id: Int, keysym: Int) {
        val button = root.findViewById<MaterialButton>(id)
        button.setOnClickListener {
            val active = !button.isActivated
            button.isActivated = active
            button.setTextColor(if (active) ACTIVE_KEY_COLOR else DEFAULT_KEY_COLOR)
            listener?.onModifierChanged(keysym, active)
        }
        modifiers[keysym] = button
    }

    companion object {
        const val KEY_BACKSPACE = 0xFF08
        const val KEY_TAB = 0xFF09
        const val KEY_RETURN = 0xFF0D
        const val KEY_ESCAPE = 0xFF1B
        const val KEY_DELETE = 0xFFFF
        const val KEY_HOME = 0xFF50
        const val KEY_LEFT = 0xFF51
        const val KEY_UP = 0xFF52
        const val KEY_RIGHT = 0xFF53
        const val KEY_DOWN = 0xFF54
        const val KEY_END = 0xFF57
        const val KEY_CONTROL_L = 0xFFE3
        const val KEY_SHIFT_L = 0xFFE1
        const val KEY_ALT_L = 0xFFE9
        const val KEY_F1 = 0xFFBE
        const val KEY_F2 = 0xFFBF
        const val KEY_F3 = 0xFFC0
        const val KEY_F4 = 0xFFC1
        const val KEY_F5 = 0xFFC2
        const val KEY_F6 = 0xFFC3
        const val KEY_F7 = 0xFFC4
        const val KEY_F8 = 0xFFC5
        const val KEY_F9 = 0xFFC6
        const val KEY_F10 = 0xFFC7
        const val KEY_F11 = 0xFFC8
        const val KEY_F12 = 0xFFC9

        private const val DEFAULT_KEY_COLOR = 0xFFE9EFFA.toInt()
        private const val ACTIVE_KEY_COLOR = 0xFF4C8DFF.toInt()
    }
}

/**
 * Text field that forwards every committed character instead of storing it.
 *
 * Top-level (not nested) because Android's XML inflater cannot instantiate
 * nested classes: `$` is not a legal character in an XML element name.
 */
class RemoteEditText @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : androidx.appcompat.widget.AppCompatEditText(context, attrs) {

    var onText: ((String) -> Unit)? = null
    var onBackspace: ((Int) -> Unit)? = null
    var onEnter: (() -> Unit)? = null

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
        val base = super.onCreateInputConnection(outAttrs) ?: return null
        var composing = StringBuilder()
        return object : InputConnectionWrapper(base, true) {
            override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
                if (!text.isNullOrEmpty()) onText?.invoke(text.toString())
                composing = StringBuilder()
                return true
            }

            override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean {
                composing = StringBuilder(text ?: "")
                return true
            }

            override fun finishComposingText(): Boolean {
                if (composing.isNotEmpty()) onText?.invoke(composing.toString())
                composing = StringBuilder()
                return true
            }

            override fun sendKeyEvent(event: KeyEvent): Boolean {
                if (event.action == KeyEvent.ACTION_DOWN) {
                    when (event.keyCode) {
                        KeyEvent.KEYCODE_DEL -> onBackspace?.invoke(1)
                        KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> onEnter?.invoke()
                        else -> {}
                    }
                }
                return true
            }

            override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                if (beforeLength > 0) onBackspace?.invoke(beforeLength)
                return true
            }
        }
    }
}
