package org.nanomuse.alpine.ui

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.google.android.material.button.MaterialButton
import com.google.android.material.progressindicator.LinearProgressIndicator
import org.nanomuse.alpine.R
import org.nanomuse.alpine.distro.DistroManager
import org.nanomuse.alpine.distro.DistroState
import org.nanomuse.alpine.distro.DownloadManager

class HomeFragment : Fragment(R.layout.fragment_home) {

    private lateinit var manager: DistroManager
    private val handler = Handler(Looper.getMainLooper())
    private var running = false

    private lateinit var tvName: TextView
    private lateinit var tvBadge: TextView
    private lateinit var tvMeta: TextView
    private lateinit var tvDetail: TextView
    private lateinit var progress: LinearProgressIndicator
    private lateinit var tvProgress: TextView
    private lateinit var tvError: TextView
    private lateinit var btnPrimary: MaterialButton
    private lateinit var btnSecondary: MaterialButton
    private lateinit var tvFree: TextView
    private lateinit var tvInstalled: TextView

    private val ticker = object : Runnable {
        override fun run() {
            if (!running) return
            refresh()
            handler.postDelayed(this, 700)
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        manager = DistroManager.get(requireContext())

        tvName = view.findViewById(R.id.tvDistroName)
        tvBadge = view.findViewById(R.id.tvStateBadge)
        tvMeta = view.findViewById(R.id.tvDistroMeta)
        tvDetail = view.findViewById(R.id.tvStatusDetail)
        progress = view.findViewById(R.id.progressSetup)
        tvProgress = view.findViewById(R.id.tvProgressDetail)
        tvError = view.findViewById(R.id.tvError)
        btnPrimary = view.findViewById(R.id.btnPrimary)
        btnSecondary = view.findViewById(R.id.btnSecondary)
        tvFree = view.findViewById(R.id.tvFree)
        tvInstalled = view.findViewById(R.id.tvInstalled)

        view.findViewById<MaterialButton>(R.id.btnStorage).setOnClickListener {
            (activity as? MainActivity)?.selectTab(R.id.tab_storage)
        }
        view.findViewById<MaterialButton>(R.id.btnOnboarding).setOnClickListener {
            OnboardingActivity.open(requireContext(), replay = true)
        }
        view.findViewById<MaterialButton>(R.id.btnHelp).setOnClickListener {
            startActivity(android.content.Intent(requireContext(), HelpActivity::class.java))
        }
        view.findViewById<MaterialButton>(R.id.btnAbout).setOnClickListener {
            startActivity(android.content.Intent(requireContext(), AboutActivity::class.java))
        }

        btnPrimary.setOnClickListener { primaryAction() }
        btnSecondary.setOnClickListener { secondaryAction() }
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

    private fun primaryAction() {
        val spec = manager.primaryDistroOrNull() ?: return
        val state = manager.status(spec.id).state
        when (state) {
            DistroState.NOT_INSTALLED, DistroState.DOWNLOADED, DistroState.FAILED, DistroState.STOPPED ->
                if (state == DistroState.STOPPED || state == DistroState.DOWNLOADED) {
                    launchDesktop(spec.id)
                } else if (state == DistroState.FAILED && manager.repository.isInstalled(spec.id)) {
                    launchDesktop(spec.id)
                } else {
                    manager.setup(spec.id)
                }
            DistroState.DOWNLOADING, DistroState.INSTALLING -> manager.cancelDownload()
            DistroState.INSTALLED -> launchDesktop(spec.id)
            DistroState.RUNNING -> DesktopActivity.open(requireContext(), spec.id)
            else -> Unit
        }
        refresh()
    }

    private fun secondaryAction() {
        val spec = manager.primaryDistroOrNull() ?: return
        val state = manager.status(spec.id).state
        when (state) {
            DistroState.RUNNING, DistroState.STARTING -> manager.stopDesktop()
            DistroState.DOWNLOADING, DistroState.INSTALLING -> manager.cancelDownload()
            else -> Unit
        }
        refresh()
    }

    private fun launchDesktop(id: String) {
        if (manager.startDesktop(id)) {
            DesktopActivity.open(requireContext(), id)
        }
    }

    private fun refresh() {
        if (!isAdded) return
        val spec = try {
            manager.primaryDistro()
        } catch (e: Exception) {
            tvDetail.text = e.message
            return
        }
        val status = manager.status(spec.id)
        val state = status.state
        val color = ContextCompat.getColor(requireContext(), UiKit.stateColor(state))

        tvName.text = spec.name
        tvBadge.text = UiKit.stateLabel(requireContext(), state)
        tvBadge.setTextColor(color)
        tvMeta.text = UiKit.faNumbers(
            "نسخه ${spec.version} • ${spec.architectures.joinToString()} • " +
                UiKit.desktopLabel(spec)
        )

        val download = manager.downloadProgress
        when (state) {
            DistroState.NOT_INSTALLED -> {
                tvDetail.text = "برای شروع، ${spec.name} را دانلود و نصب کنید. حجم دانلود ${UiKit.humanBytes(spec.rootfs.downloadBytes)} است."
            }
            DistroState.DOWNLOADING -> {
                tvDetail.text = "در حال دریافت فایل RootFS از منبع رسمی و بررسی SHA256 پس از پایان دانلود."
            }
            DistroState.DOWNLOADED -> tvDetail.text = "دانلود کامل شد و صحت فایل تأیید شد."
            DistroState.INSTALLING -> tvDetail.text = manager.phaseFa.ifBlank { "در حال استخراج امن فایل‌ها…" }
            DistroState.INSTALLED -> tvDetail.text =
                if (spec.desktop.kind == "console") "سیستم نصب شده و آماده اجراست. ترمینال را شروع کنید."
                else "سیستم نصب شده و آماده اجراست. دسکتاپ را شروع کنید."
            DistroState.STARTING -> tvDetail.text =
                if (spec.desktop.kind == "console") "در حال اجرای PRoot و راه‌اندازی ترمینال…"
                else "در حال اجرای PRoot و راه‌اندازی ${UiKit.desktopLabel(spec)}…"
            DistroState.RUNNING -> tvDetail.text =
                if (spec.desktop.kind == "console") "ترمینال لینوکس در حال اجراست. برای تایپ، ترمینال را باز کنید."
                else "دسکتاپ لینوکس در حال اجراست. برای کنترل کامل، دسکتاپ را باز کنید."
            DistroState.STOPPING -> tvDetail.text = "در حال توقف امن جلسه دسکتاپ…"
            DistroState.STOPPED -> tvDetail.text = "جلسه قبلی متوقف شد. می‌توانید دوباره شروع کنید."
            DistroState.FAILED -> tvDetail.text = "عملیات قبلی ناموفق بود. می‌توانید دوباره تلاش کنید."
        }

        val busy = state == DistroState.DOWNLOADING || state == DistroState.INSTALLING
        val starting = state == DistroState.STARTING
        progress.visibility = if (busy || starting) View.VISIBLE else View.GONE
        tvProgress.visibility = progress.visibility

        when {
            state == DistroState.DOWNLOADING && download != null -> {
                progress.isIndeterminate = false
                if (download.total > 0) {
                    progress.max = 100
                    progress.setProgressCompat(download.percent, true)
                } else {
                    progress.isIndeterminate = true
                }
                val speed = if (download.bytesPerSecond > 0) {
                    " • " + UiKit.humanBytes(download.bytesPerSecond) + " بر ثانیه"
                } else ""
                val eta = UiKit.etaSeconds(download.etaSeconds).let { if (it.isBlank()) "" else " • $it باقی‌مانده" }
                tvProgress.text = UiKit.humanBytes(download.downloaded) + " از " +
                    UiKit.humanBytes(download.total) + speed + eta
            }
            state == DistroState.INSTALLING -> {
                progress.isIndeterminate = false
                progress.max = 100
                progress.setProgressCompat(manager.installPercent.coerceIn(0, 100), true)
                tvProgress.text = "${UiKit.faNumbers(manager.installPercent.toString())}٪ — ${manager.phaseFa}"
            }
            starting -> {
                progress.isIndeterminate = true
                tvProgress.text = "این مرحله ممکن است تا یک دقیقه طول بکشد."
            }
            else -> progress.isIndeterminate = false
        }

        val errorText = status.errorFa ?: manager.lastErrorFa
        tvError.visibility = if (errorText.isNullOrBlank() || state == DistroState.RUNNING) View.GONE else View.VISIBLE
        tvError.text = errorText

        when (state) {
            DistroState.NOT_INSTALLED, DistroState.DOWNLOADED -> {
                btnPrimary.text = getString(R.string.action_setup)
                btnPrimary.isEnabled = !manager.isBusy()
                btnSecondary.visibility = View.GONE
            }
            DistroState.FAILED -> {
                btnPrimary.text = if (manager.repository.isInstalled(spec.id)) getString(R.string.action_retry) else getString(R.string.action_retry)
                btnPrimary.isEnabled = !manager.isBusy()
                btnSecondary.visibility = View.GONE
            }
            DistroState.DOWNLOADING, DistroState.INSTALLING -> {
                btnPrimary.text = getString(R.string.action_cancel)
                btnPrimary.isEnabled = state == DistroState.DOWNLOADING
                btnSecondary.visibility = View.GONE
            }
            DistroState.INSTALLED, DistroState.STOPPED -> {
                btnPrimary.text = if (spec.desktop.kind == "console") "شروع ترمینال"
                else getString(R.string.action_start)
                btnPrimary.isEnabled = true
                btnSecondary.visibility = View.GONE
            }
            DistroState.STARTING -> {
                btnPrimary.text = getString(R.string.state_starting)
                btnPrimary.isEnabled = false
                btnSecondary.visibility = View.VISIBLE
                btnSecondary.text = getString(R.string.action_stop)
            }
            DistroState.RUNNING -> {
                btnPrimary.text = getString(R.string.action_open)
                btnPrimary.isEnabled = true
                btnSecondary.visibility = View.VISIBLE
                btnSecondary.text = getString(R.string.action_stop)
            }
            DistroState.STOPPING -> {
                btnPrimary.text = getString(R.string.state_stopping)
                btnPrimary.isEnabled = false
                btnSecondary.visibility = View.GONE
            }
        }

        val report = manager.storage.report(spec)
        tvFree.text = UiKit.humanBytes(report.freeBytes)
        tvInstalled.text = if (report.installedBytes > 0) {
            UiKit.humanBytes(report.installedBytes)
        } else {
            getString(R.string.label_no_data)
        }
    }
}
