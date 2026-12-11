package org.nanomuse.alpine

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView

/**
 * Full-screen noVNC client. The service does the heavy lifting (rootfs + proot
 * + Xvnc); this activity just watches files/status.txt and swaps to the
 * WebView once websockify answers on loopback.
 */
class MainActivity : Activity() {

    private lateinit var web: WebView
    private lateinit var overlay: LinearLayout
    private lateinit var statusText: TextView
    private lateinit var spinner: ProgressBar
    private lateinit var retry: Button

    private val handler = Handler(Looper.getMainLooper())
    private var loaded = false
    private var finished = false

    private val poll = object : Runnable {
        override fun run() {
            if (finished) return
            val s = DesktopService.readStatus(this@MainActivity)
            when {
                s.startsWith("READY|") -> showDesktop(s.substringAfter('|'))
                s.startsWith("ERROR|") -> showError(s.substringAfter('|'))
                s.startsWith("PROGRESS|") -> showProgress(s.substringAfter('|'))
                s.isEmpty() -> showProgress("در حال راه‌اندازی سرویس…")
                else -> showProgress(s.take(120))
            }
            handler.postDelayed(this, 800)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = FrameLayout(this)
        root.setBackgroundColor(Color.parseColor("#0e162c"))

        web = WebView(this)
        web.visibility = View.GONE
        web.setBackgroundColor(Color.BLACK)
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = false
            displayZoomControls = false
            setSupportZoom(false)
            allowFileAccess = false
            allowContentAccess = false
            cacheMode = WebSettings.LOAD_NO_CACHE
            mediaPlaybackRequiresUserGesture = false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            }
        }
        web.webViewClient = WebViewClient()
        web.webChromeClient = WebChromeClient()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
            WebView.setWebContentsDebuggingEnabled(true)
        }
        root.addView(
            web,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        overlay = LinearLayout(this)
        overlay.orientation = LinearLayout.VERTICAL
        overlay.gravity = Gravity.CENTER
        overlay.setBackgroundColor(Color.parseColor("#0e162c"))
        overlay.setPadding(48, 48, 48, 48)

        spinner = ProgressBar(this)
        spinner.isIndeterminate = true
        overlay.addView(spinner)

        statusText = TextView(this)
        statusText.setTextColor(Color.parseColor("#cfe3ff"))
        statusText.textSize = 15f
        statusText.gravity = Gravity.CENTER
        statusText.setPadding(0, 32, 0, 32)
        overlay.addView(statusText)

        retry = Button(this)
        retry.text = "تلاش دوباره"
        retry.visibility = View.GONE
        retry.setOnClickListener {
            loaded = false
            retry.visibility = View.GONE
            spinner.visibility = View.VISIBLE
            web.visibility = View.GONE
            startDesktopService()
        }
        overlay.addView(retry)

        root.addView(
            overlay,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        setContentView(root)

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        if (Build.VERSION.SDK_INT >= 23) {
            requestPermissions(
                arrayOf(
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE
                ), 2
            )
        }

        startDesktopService()
        handler.post(poll)
    }

    private fun startDesktopService() {
        val i = Intent(this, DesktopService::class.java).setAction(DesktopService.ACTION_START)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(i) else startService(i)
    }

    private fun showProgress(msg: String) {
        overlay.visibility = View.VISIBLE
        spinner.visibility = View.VISIBLE
        retry.visibility = View.GONE
        statusText.text = msg
    }

    private fun showError(msg: String) {
        overlay.visibility = View.VISIBLE
        spinner.visibility = View.GONE
        retry.visibility = View.VISIBLE
        statusText.text = msg
    }

    private fun showDesktop(url: String) {
        if (loaded) return
        loaded = true
        overlay.visibility = View.GONE
        web.visibility = View.VISIBLE
        web.loadUrl(url)
    }

    override fun onBackPressed() {
        if (::web.isInitialized && web.canGoBack()) web.goBack() else moveTaskToBack(true)
    }

    override fun onDestroy() {
        finished = true
        handler.removeCallbacks(poll)
        if (::web.isInitialized) {
            (web.parent as? ViewGroup)?.removeView(web)
            web.loadUrl("about:blank")
            web.destroy()
        }
        super.onDestroy()
    }
}