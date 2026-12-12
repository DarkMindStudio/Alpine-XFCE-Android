package org.nanomuse.alpine.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import org.nanomuse.alpine.R
import org.nanomuse.alpine.core.Space
import org.nanomuse.alpine.distro.DistroManager
import org.nanomuse.alpine.distro.DistroState
import java.net.URI

class DistroDetailActivity : BaseActivity() {

    private lateinit var manager: DistroManager
    private lateinit var distroId: String
    private val handler = Handler(Looper.getMainLooper())
    private var running = false

    private lateinit var tvState: TextView
    private lateinit var tvDescription: TextView
    private lateinit var progress: LinearProgressIndicator
    private lateinit var tvProgress: TextView
    private lateinit var tvError: TextView
    private lateinit var btnPrimary: MaterialButton
    private lateinit var btnSecondary: MaterialButton
    private lateinit var btnDanger: MaterialButton

    private val ticker = object : Runnable {
        override fun run() {
            if (!running) return
            refresh()
            handler.postDelayed(this, 700)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_distro_detail)
        manager = DistroManager.get(this)
        val resolvedId = intent.getStringExtra(EXTRA_ID) ?: manager.primaryDistroOrNull()?.id
        if (resolvedId == null) {
            finish()
            return
        }
        distroId = resolvedId

        findViewById<MaterialToolbar>(R.id.toolbar).setNavigationOnClickListener { finish() }
        tvState = findViewById(R.id.tvState)
        tvDescription = findViewById(R.id.tvDescription)
        progress = findViewById(R.id.progress)
        tvProgress = findViewById(R.id.tvProgress)
        tvError = findViewById(R.id.tvError)
        btnPrimary = findViewById(R.id.btnPrimary)
        btnSecondary = findViewById(R.id.btnSecondary)
        btnDanger = findViewById(R.id.btnDanger)

        val spec = manager.spec(distroId)
        if (spec == null) {
            finish()
            return
        }

        findViewById<TextView>(R.id.tvName).text = spec.name
        tvDescription.text = spec.description
        findViewById<TextView>(R.id.tvVersion).text = UiKit.faNumbers(spec.version)
        findViewById<TextView>(R.id.tvArch).text = spec.architectures.joinToString()
        findViewById<TextView>(R.id.tvDownload).text =
            UiKit.humanBytes(spec.rootfs.downloadBytes) + " (" + getString(R.string.label_estimated) + ")"
        findViewById<TextView>(R.id.tvMinStorage).text = UiKit.humanBytes(spec.minResources.storageBytes)
        findViewById<TextView>(R.id.tvMinMemory).text = UiKit.humanBytes(spec.minResources.memoryBytes)
        findViewById<TextView>(R.id.tvChecksum).text = spec.rootfs.sha256
        findViewById<TextView>(R.id.tvSource).text = try {
            URI(spec.rootfs.url).host ?: spec.rootfs.url
        } catch (_: Exception) {
            spec.rootfs.url
        }

        btnPrimary.setOnClickListener { onPrimary() }
        btnSecondary.setOnClickListener { onSecondary() }
        btnDanger.setOnClickListener { confirmUninstall() }
    }

    override fun onResume() {
        super.onResume()
        running = true
        handler.post(ticker)
    }

    override fun onPause() {
        running = false
        handler.removeCallbacks(ticker)
        super.onPause()
    }

    private fun onPrimary() {
        val state = manager.status(distroId).state
        when (state) {
            DistroState.NOT_INSTALLED, DistroState.DOWNLOADED, DistroState.FAILED -> manager.setup(distroId)
            DistroState.DOWNLOADING -> manager.cancelDownload()
            DistroState.INSTALLED, DistroState.STOPPED -> {
                if (manager.startDesktop(distroId)) DesktopActivity.open(this, distroId)
            }
            DistroState.RUNNING -> DesktopActivity.open(this, distroId)
            else -> Unit
        }
        refresh()
    }

    private fun onSecondary() {
        val state = manager.status(distroId).state
        when (state) {
            DistroState.RUNNING, DistroState.STARTING -> manager.stopDesktop()
            DistroState.DOWNLOADED -> {
                manager.clearDownload(distroId)
                Toast.makeText(this, "فایل دانلود حذف شد.", Toast.LENGTH_SHORT).show()
            }
            else -> Unit
        }
        refresh()
    }

    private fun confirmUninstall() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.storage_uninstall_title)
            .setMessage(R.string.storage_uninstall_message)
            .setNegativeButton(R.string.dialog_cancel, null)
            .setPositiveButton(R.string.action_uninstall) { _, _ ->
                manager.uninstall(distroId)
                refresh()
            }
            .show()
    }

    private fun refresh() {
        val spec = manager.spec(distroId) ?: return
        val status = manager.status(distroId)
        val state = status.state
        tvState.text = UiKit.stateLabel(this, state)
        tvState.setTextColor(ContextCompat.getColor(this, UiKit.stateColor(state)))

        val download = manager.downloadProgress
        val busy = state == DistroState.DOWNLOADING || state == DistroState.INSTALLING ||
            state == DistroState.STARTING
        progress.visibility = if (busy) View.VISIBLE else View.GONE
        tvProgress.visibility = progress.visibility
        progress.isIndeterminate = false

        when {
            state == DistroState.DOWNLOADING -> {
                if (download?.total ?: 0 > 0) {
                    progress.max = 100
                    progress.setProgressCompat(download!!.percent, true)
                    tvProgress.text = UiKit.humanBytes(download.downloaded) + " از " +
                        UiKit.humanBytes(download.total) + " • " +
                        UiKit.humanBytes(download.bytesPerSecond) + " بر ثانیه"
                } else {
                    progress.isIndeterminate = true
                    tvProgress.text = "در حال اتصال به سرور دانلود…"
                }
            }
            state == DistroState.INSTALLING -> {
                progress.max = 100
                progress.setProgressCompat(manager.installPercent.coerceIn(0, 100), true)
                tvProgress.text = "${UiKit.faNumbers(manager.installPercent.toString())}٪ — ${manager.phaseFa}"
            }
            state == DistroState.STARTING -> {
                progress.isIndeterminate = true
                tvProgress.text = getString(R.string.state_starting)
            }
        }

        val errorText = status.errorFa ?: manager.lastErrorFa
        tvError.visibility = if (errorText.isNullOrBlank()) View.GONE else View.VISIBLE
        tvError.text = errorText

        btnPrimary.isEnabled = state != DistroState.INSTALLING && state != DistroState.STARTING &&
            state != DistroState.STOPPING
        btnPrimary.text = when (state) {
            DistroState.NOT_INSTALLED, DistroState.DOWNLOADED, DistroState.FAILED -> getString(R.string.action_setup)
            DistroState.DOWNLOADING -> getString(R.string.action_cancel)
            DistroState.INSTALLING -> getString(R.string.state_installing)
            DistroState.INSTALLED, DistroState.STOPPED ->
                if (spec.desktop.kind == "console") "شروع ترمینال" else getString(R.string.action_start)
            DistroState.STARTING -> getString(R.string.state_starting)
            DistroState.RUNNING -> getString(R.string.action_open)
            DistroState.STOPPING -> getString(R.string.state_stopping)
        }

        btnSecondary.visibility = when (state) {
            DistroState.RUNNING, DistroState.STARTING -> View.VISIBLE
            DistroState.DOWNLOADED -> View.VISIBLE
            else -> View.GONE
        }
        btnSecondary.text = when (state) {
            DistroState.DOWNLOADED -> "حذف فایل دانلود"
            else -> getString(R.string.action_stop)
        }

        btnDanger.visibility = if (state == DistroState.INSTALLED || state == DistroState.RUNNING ||
            state == DistroState.STOPPED || state == DistroState.FAILED
        ) View.VISIBLE else View.GONE
        btnDanger.isEnabled = state != DistroState.INSTALLING && state != DistroState.STOPPING

        val report = manager.storage.report(spec)
        tvDescription.text = buildString {
            append(spec.description)
            append("\n\n")
            append("فضای آزاد فعلی: ")
            append(Space.human(report.freeBytes))
        }
    }

    companion object {
        private const val EXTRA_ID = "distro_id"

        fun intent(context: Context, id: String): Intent =
            Intent(context, DistroDetailActivity::class.java).putExtra(EXTRA_ID, id)
    }
}
