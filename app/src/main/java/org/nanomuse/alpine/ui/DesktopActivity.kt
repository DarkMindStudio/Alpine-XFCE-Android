package org.nanomuse.alpine.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.PopupMenu
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.json.JSONObject
import org.nanomuse.alpine.R
import org.nanomuse.alpine.core.AppLog
import org.nanomuse.alpine.core.MouseMode
import org.nanomuse.alpine.distro.DistroManager
import org.nanomuse.alpine.distro.DistroState
import org.nanomuse.alpine.distro.SessionRegistry
import org.nanomuse.alpine.service.DesktopService
import org.nanomuse.alpine.ui.desktop.FloatingControlBar
import org.nanomuse.alpine.ui.desktop.KeyboardPanel
import org.nanomuse.alpine.ui.desktop.TouchpadView
import java.util.Locale

/**
 * Shows the live noVNC desktop and hosts the native controls: movable control
 * bar, three mouse modes, Persian keyboard with special keys and fullscreen.
 */
class DesktopActivity : BaseActivity(),
    FloatingControlBar.Listener,
    KeyboardPanel.Listener,
    TouchpadView.Listener {

    private lateinit var manager: DistroManager
    private lateinit var distroId: String

    private lateinit var root: FrameLayout
    private lateinit var web: WebView
    private lateinit var overlay: View
    private lateinit var spinner: ProgressBar
    private lateinit var tvConnecting: TextView
    private lateinit var tvError: TextView
    private lateinit var btnRetry: MaterialButton

    private lateinit var bar: FloatingControlBar
    private lateinit var keyboard: KeyboardPanel
    private lateinit var input: TouchpadView

    private val handler = Handler(Looper.getMainLooper())
    private var sessionUrl: String? = null
    private var pageConnected = false
    private var pollAttempts = 0
    private var fullscreen = true
    private var destroyed = false
    private var isConsole = false
    private var lastOrientation = Configuration.ORIENTATION_UNDEFINED
    private var pendingRotation = false
    private var pendingReload = false
    private val heldKeys = HashSet<Int>()

    private val poll = object : Runnable {
        override fun run() = tickSession()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_desktop)
        AppLog.init(filesDir)

        manager = DistroManager.get(this)
        val resolvedId = intent.getStringExtra(EXTRA_ID)
            ?: SessionRegistry.activeDistroId
            ?: manager.settings.lastDistroId
            ?: manager.primaryDistroOrNull()?.id
        if (resolvedId == null) {
            finish()
            return
        }
        distroId = resolvedId
        isConsole = manager.spec(distroId)?.desktop?.kind == "console"
        lastOrientation = resources.configuration.orientation

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }

        root = findViewById(R.id.root)
        web = findViewById(R.id.web)
        overlay = findViewById(R.id.overlay)
        spinner = findViewById(R.id.spinner)
        tvConnecting = findViewById(R.id.tvConnecting)
        tvError = findViewById(R.id.tvError)
        btnRetry = findViewById(R.id.btnRetry)

        input = TouchpadView(this)
        root.addView(input, 1, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))
        if (isConsole) input.visibility = View.GONE

        bar = FloatingControlBar(this)
        findViewById<FrameLayout>(R.id.barHost).addView(
            bar,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        keyboard = KeyboardPanel(this)
        findViewById<FrameLayout>(R.id.keyboardHost).addView(
            keyboard,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
        )

        input.listener = this
        bar.listener = this
        keyboard.listener = this

        if (isConsole) {
            bar.setConsoleMode()
        } else {
            input.sensitivity = manager.settings.sensitivity
            applyMode(manager.settings.mouseMode, announce = false)
        }

        btnRetry.setOnClickListener { retry() }
        configureWebView()
        applyFullscreen(true)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (keyboard.isPanelVisible()) {
                    keyboard.hide()
                } else {
                    finish()
                }
            }
        })

        if ((applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            WebView.setWebContentsDebuggingEnabled(true)
        } else {
            WebView.setWebContentsDebuggingEnabled(false)
        }

        waitForSession()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val newId = intent.getStringExtra(EXTRA_ID) ?: return
        if (newId != distroId) {
            finish()
            startActivity(Intent(this, DesktopActivity::class.java).putExtra(EXTRA_ID, newId))
            return
        }
        handler.removeCallbacks(poll)
        sessionUrl = null
        pageConnected = false
        waitForSession()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (fullscreen) applyFullscreen(true)
        if (isConsole) return
        val orientation = newConfig.orientation
        if (lastOrientation == Configuration.ORIENTATION_UNDEFINED) {
            lastOrientation = orientation
            return
        }
        if (orientation == lastOrientation) return
        lastOrientation = orientation
        val state = manager.status(distroId).state
        if (state != DistroState.STARTING && state != DistroState.RUNNING) return
        if (SessionRegistry.isActive(distroId)) {
            restartForOrientation()
        } else {
            // First-start provisioning must not be interrupted by a rotation.
            pendingRotation = true
        }
    }

    private fun restartForOrientation() {
        handler.removeCallbacks(poll)
        sessionUrl = null
        pageConnected = false
        if (manager.restartDesktop(distroId)) {
            showConnecting(getString(R.string.desktop_rotating))
            handler.postDelayed(poll, 300)
        }
    }

    // ---------------------------------------------------------------- web view

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView() {
        with(web.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = false
            allowContentAccess = false
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            loadWithOverviewMode = true
            useWideViewPort = true
            cacheMode = WebSettings.LOAD_NO_CACHE
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }
        web.setBackgroundColor(Color.BLACK)
        web.isLongClickable = false
        web.setOnLongClickListener { true }
        web.addJavascriptInterface(Bridge(), "LMBridge")
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val url = request?.url?.toString() ?: return true
                return !(url.startsWith("http://127.0.0.1:") || url.startsWith("http://localhost:"))
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                if (isConsole && url != null && url.startsWith("http://127.0.0.1:")) {
                    pageConnected = true
                    overlay.visibility = View.GONE
                    bar.setConnectionColor(R.color.accent)
                    web.requestFocus()
                }
            }
        }
    }

    private inner class Bridge {
        @JavascriptInterface
        fun onState(status: String, error: String) {
            runOnUiThread { onPageState(status, error) }
        }
    }

    private fun onPageState(status: String, error: String) {
        if (destroyed) return
        AppLog.i(TAG, "page state: $status ${error.take(80)}")
        when (status) {
            "connected" -> {
                pageConnected = true
                pendingReload = false
                overlay.visibility = View.GONE
                bar.setConnectionColor(R.color.accent)
                handler.removeCallbacks(poll)
                if (pendingRotation && !isConsole) {
                    pendingRotation = false
                    restartForOrientation()
                }
            }
            "connecting" -> {
                if (!pageConnected) {
                    bar.setConnectionColor(R.color.warn)
                    showConnecting(getString(R.string.desktop_connecting))
                }
            }
            "disconnected" -> {
                pageConnected = false
                bar.setConnectionColor(R.color.danger)
                showError(getString(R.string.desktop_connection_failed))
                handler.removeCallbacks(poll)
                handler.postDelayed(poll, 1000)
            }
            else -> {
                pageConnected = false
                bar.setConnectionColor(R.color.danger)
                showError(
                    if (error.isBlank()) getString(R.string.desktop_connection_failed) else
                        getString(R.string.desktop_connection_failed) + "\n" + error
                )
                handler.removeCallbacks(poll)
                handler.postDelayed(poll, 1000)
            }
        }
    }

    // ---------------------------------------------------------------- lifecycle

    private fun waitForSession() {
        handler.removeCallbacks(poll)
        pageConnected = false
        showConnecting(getString(R.string.desktop_connecting))
        bar.setConnectionColor(R.color.warn)
        pollAttempts = 0
        val url = SessionRegistry.vncUrl.takeIf { SessionRegistry.isActive(distroId) }
        if (url != null) {
            loadPage(url)
        } else {
            handler.postDelayed(poll, 400)
        }
    }

    private fun tickSession() {
        if (destroyed || isFinishing) return
        val url = SessionRegistry.vncUrl.takeIf { SessionRegistry.isActive(distroId) }
        if (url != null) {
            if (url != sessionUrl || pendingReload) {
                loadPage(url)
                return
            }
            if (pageConnected) return
            // The page is loaded but noVNC has not connected yet. Keep waiting
            // without reloading it over and over.
            if (++pollAttempts > 120) {
                val state = manager.status(distroId).state
                if (state == DistroState.STARTING && DesktopService.isServiceAlive) {
                    pollAttempts = 60
                    handler.postDelayed(poll, 1500)
                    return
                }
                showError(getString(R.string.desktop_connection_failed))
                return
            }
            handler.postDelayed(poll, 700)
            return
        }

        val status = manager.status(distroId)
        if (status.state == DistroState.FAILED) {
            showError(status.errorFa ?: getString(R.string.desktop_connection_failed))
            return
        }
        if (status.state == DistroState.STARTING && DesktopService.isServiceAlive) {
            // Debian installs its desktop on the first start. That can take
            // several minutes, so the viewer must not give up early.
            if (++pollAttempts % 30 == 0) {
                showConnecting(getString(R.string.desktop_preparing))
            }
            handler.postDelayed(poll, 1000)
            return
        }
        if (++pollAttempts > 240 ||
            (!DesktopService.isServiceAlive && status.state == DistroState.INSTALLED)
        ) {
            showError(getString(R.string.desktop_connection_failed))
            return
        }
        handler.postDelayed(poll, 500)
    }

    private fun loadPage(url: String) {
        if (sessionUrl == url && pageConnected) return
        sessionUrl = url
        pendingReload = false
        AppLog.i(TAG, "loading desktop page")
        web.loadUrl(url)
        // The page reports its own state, but a periodic check is what notices
        // a restarted session that now listens on a different port.
        handler.removeCallbacks(poll)
        handler.postDelayed(poll, 1200)
    }

    private fun retry() {
        keyboard.hide()
        handler.removeCallbacks(poll)
        pendingReload = false
        val url = SessionRegistry.vncUrl
        if (url != null) {
            // A dead guest leaves the page "connected" to a stale URL. Give the
            // session a real restart instead of reloading the same dead page.
            sessionUrl = null
            if (DesktopService.isServiceAlive) {
                manager.restartDesktop(distroId)
                showConnecting(getString(R.string.desktop_rotating))
            }
            handler.postDelayed(poll, 400)
            return
        }
        val status = manager.status(distroId)
        if (!DesktopService.isServiceAlive &&
            (status.state == DistroState.INSTALLED || status.state == DistroState.STOPPED ||
                status.state == DistroState.FAILED)
        ) {
            manager.startDesktop(distroId)
        }
        waitForSession()
    }

    private fun showConnecting(text: String) {
        overlay.visibility = View.VISIBLE
        spinner.visibility = View.VISIBLE
        tvConnecting.visibility = View.VISIBLE
        tvConnecting.text = text
        tvError.visibility = View.GONE
        btnRetry.visibility = View.GONE
    }

    private fun showError(text: String) {
        overlay.visibility = View.VISIBLE
        spinner.visibility = View.GONE
        tvConnecting.visibility = View.GONE
        tvError.visibility = View.VISIBLE
        tvError.text = text
        btnRetry.visibility = View.VISIBLE
    }

    private fun applyFullscreen(value: Boolean) {
        fullscreen = value
        // In fullscreen the WebView owns the whole panel (including the cutout
        // and gesture areas); with bars visible it is inset so nothing hides
        // behind them. This is what makes landscape use every pixel.
        WindowCompat.setDecorFitsSystemWindows(window, !value)
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (value) {
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK
        window.decorView.requestApplyInsets()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && fullscreen) applyFullscreen(true)
    }

    override fun onResume() {
        super.onResume()
        web.onResume()
        if (SessionRegistry.vncUrl == null && !pageConnected) {
            waitForSession()
        }
    }

    override fun onPause() {
        keyboard.hide()
        web.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        destroyed = true
        handler.removeCallbacksAndMessages(null)
        web.stopLoading()
        web.destroy()
        super.onDestroy()
    }

    // ------------------------------------------------------------- control bar

    override fun onModeRequested(anchor: View) {
        val popup = PopupMenu(this, anchor)
        val modes = MouseMode.entries
        modes.forEachIndexed { index, mode ->
            popup.menu.add(0, index, index, mode.titleFa)
        }
        popup.setOnMenuItemClickListener { item ->
            val mode = modes.getOrNull(item.itemId) ?: return@setOnMenuItemClickListener false
            applyMode(mode, announce = true)
            true
        }
        popup.show()
    }

    private fun applyMode(mode: MouseMode, announce: Boolean) {
        if (isConsole) return
        manager.settings.mouseMode = mode
        input.sensitivity = manager.settings.sensitivity
        input.mode = mode
        bar.setMode(mode)
        if (announce) {
            Toast.makeText(this, mode.titleFa + ": " + mode.descriptionFa, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onLeftClick() = dispatchJs("LM.click(0)")

    override fun onRightClick() = dispatchJs("LM.click(2)")

    override fun onScroll(steps: Int) = dispatchJs("LM.wheel($steps)")

    override fun onKeyboardToggle() {
        if (keyboard.isPanelVisible()) keyboard.hide() else keyboard.show()
    }

    override fun onFullscreenToggle() {
        applyFullscreen(!fullscreen)
    }

    override fun onStopRequested() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.action_stop)
            .setMessage("جلسه فعلی دسکتاپ بسته می‌شود. فایل‌ها و تغییرات شما حفظ می‌شوند.")
            .setNegativeButton(R.string.dialog_cancel, null)
            .setPositiveButton(R.string.action_stop) { _, _ ->
                manager.stopDesktop()
                handler.postDelayed({ if (!isFinishing) finish() }, 250)
            }
            .show()
    }

    // ---------------------------------------------------------------- keyboard

    override fun onTextCommitted(text: String) {
        dispatchJs("LM.text(${JSONObject.quote(text)})")
    }

    override fun onBackspace(count: Int) {
        dispatchJs("LM.backspace($count)")
    }

    override fun onSpecialKey(keysym: Int) {
        dispatchJs("LM.key($keysym,true)")
        handler.postDelayed({ dispatchJs("LM.key($keysym,false)") }, 45)
    }

    override fun onModifierChanged(keysym: Int, active: Boolean) {
        dispatchJs("LM.key($keysym,${if (active) "true" else "false"})")
    }

    // ---------------------------------------------------------------- touchpad

    override fun onMoveRel(dx: Float, dy: Float) {
        dispatchJs(String.format(Locale.US, "LM.moveRel(%.5f,%.5f)", dx, dy))
    }

    override fun onDownClient(x: Float, y: Float) {
        dispatchJs(String.format(Locale.US, "LM.downClient(%.1f,%.1f,0)", x, y))
    }

    override fun onMoveClient(x: Float, y: Float) {
        dispatchJs(String.format(Locale.US, "LM.moveClient(%.1f,%.1f)", x, y))
    }

    override fun onUpClient(x: Float, y: Float) {
        dispatchJs(String.format(Locale.US, "LM.upClient(%.1f,%.1f,0)", x, y))
    }

    override fun onTap() = dispatchJs("LM.click(0)")

    // onRightClick() and onScroll() are shared with FloatingControlBar.Listener:
    // both mean "act on the remote pointer", so a single implementation is correct.

    private fun dispatchJs(code: String) {
        if (!pageConnected || destroyed) return
        web.evaluateJavascript(code, null)
    }

    // ------------------------------------------------------------ hardware keys

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (!pageConnected) return super.dispatchKeyEvent(event)
        if (keyboard.isPanelVisible() && keyboard.hasRemoteFocus()) {
            return super.dispatchKeyEvent(event)
        }
        if (event.deviceId == KeyCharacterMap.VIRTUAL_KEYBOARD) {
            return super.dispatchKeyEvent(event)
        }
        val keysym = keysymOf(event) ?: return super.dispatchKeyEvent(event)
        when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                if (heldKeys.add(keysym)) dispatchJs("LM.key($keysym,true)")
                return true
            }
            KeyEvent.ACTION_UP -> {
                if (heldKeys.remove(keysym)) dispatchJs("LM.key($keysym,false)")
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun keysymOf(event: KeyEvent): Int? {
        when (event.keyCode) {
            KeyEvent.KEYCODE_DEL -> return 0xFF08
            KeyEvent.KEYCODE_TAB -> return 0xFF09
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> return 0xFF0D
            KeyEvent.KEYCODE_ESCAPE -> return 0xFF1B
            KeyEvent.KEYCODE_FORWARD_DEL -> return 0xFFFF
            KeyEvent.KEYCODE_DPAD_LEFT -> return 0xFF51
            KeyEvent.KEYCODE_DPAD_UP -> return 0xFF52
            KeyEvent.KEYCODE_DPAD_RIGHT -> return 0xFF53
            KeyEvent.KEYCODE_DPAD_DOWN -> return 0xFF54
            KeyEvent.KEYCODE_MOVE_HOME -> return 0xFF50
            KeyEvent.KEYCODE_MOVE_END -> return 0xFF57
            KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_CTRL_RIGHT -> return 0xFFE3
            KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT -> return 0xFFE1
            KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_ALT_RIGHT -> return 0xFFE9
            KeyEvent.KEYCODE_F1 -> return 0xFFBE
            KeyEvent.KEYCODE_F2 -> return 0xFFBF
            KeyEvent.KEYCODE_F3 -> return 0xFFC0
            KeyEvent.KEYCODE_F4 -> return 0xFFC1
            KeyEvent.KEYCODE_F5 -> return 0xFFC2
            KeyEvent.KEYCODE_F6 -> return 0xFFC3
            KeyEvent.KEYCODE_F7 -> return 0xFFC4
            KeyEvent.KEYCODE_F8 -> return 0xFFC5
            KeyEvent.KEYCODE_F9 -> return 0xFFC6
            KeyEvent.KEYCODE_F10 -> return 0xFFC7
            KeyEvent.KEYCODE_F11 -> return 0xFFC8
            KeyEvent.KEYCODE_F12 -> return 0xFFC9
        }

        // Ctrl+letter would otherwise produce a control character keysym.
        if (event.isCtrlPressed && event.keyCode in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z) {
            return 'a'.code + (event.keyCode - KeyEvent.KEYCODE_A)
        }

        val unicode = event.getUnicodeChar(event.metaState)
        if (unicode <= 0) return null
        return if (unicode < 0x100) unicode else (0x01000000 + unicode)
    }

    companion object {
        private const val TAG = "DesktopActivity"
        private const val EXTRA_ID = "distro_id"

        fun open(context: Context, id: String) {
            val intent = Intent(context, DesktopActivity::class.java).putExtra(EXTRA_ID, id)
            if (context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }
}
